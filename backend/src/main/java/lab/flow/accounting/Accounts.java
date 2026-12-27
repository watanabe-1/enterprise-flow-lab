package lab.flow.accounting;

import static lab.flow.accounting.Ledger.*;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/accounting")
class Accounts {

  private final JdbcTemplate db;
  private final Ledger ledger;

  Accounts(JdbcTemplate db, Ledger ledger) {
    this.db = db;
    this.ledger = ledger;
  }

  record Command(UUID key, String action, String document, String amount, Long original) {}

  record Payment(long id, String action, String document, long amount, Long original) {}

  private static final String SELECT_PAYMENT =
    "SELECT id,action,document,amount,original FROM settlement ";

  private List<Payment> payments(String filter, Object... args) {
    return db.query(
      SELECT_PAYMENT + filter,
      (r, i) ->
        new Payment(
          r.getLong(1),
          r.getString(2),
          r.getString(3),
          r.getLong(4),
          r.getObject(5, Long.class)
        ),
      args
    );
  }

  private String login(JwtAuthenticationToken who) {
    return who.getToken().getClaimAsString("preferred_username");
  }

  private BigDecimal balance(String code) {
    return db.queryForObject(
      "SELECT balance FROM account_balances WHERE code=?",
      BigDecimal.class,
      code
    );
  }

  @PostMapping
  @Transactional
  public Payment settle(@RequestBody Command cmd, JwtAuthenticationToken who) {
    String actor = login(who);
    valid(
      cmd.key() != null &&
        cmd.action() != null &&
        Set.of("PAY", "COLLECT", "REVERSE", "REPAY").contains(cmd.action())
    );
    boolean reverse = cmd.action().equals("REVERSE");
    valid(
      reverse
        ? cmd.original() != null && cmd.amount() == null && cmd.document() == null
        : cmd.original() == null &&
            cmd.document() != null &&
            !cmd.document().isBlank() &&
            cmd.amount() != null &&
            cmd.amount().matches("[1-9][0-9]{0,18}") &&
            new BigDecimal(cmd.amount()).compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) <= 0
    );
    db.queryForObject(
      "SELECT pg_advisory_xact_lock(hashtextextended(?,0))",
      Object.class,
      "payment/" + actor + "/" + cmd.key()
    );
    var prior = payments("WHERE actor=? AND request_key=?", actor, cmd.key());
    if (!prior.isEmpty()) {
      var p = prior.getFirst();
      require(
        !db.queryForObject(
          "SELECT EXISTS(SELECT 1 FROM import_payment WHERE payment=?)",
          Boolean.class,
          p.id()
        )
      );
      require(
        cmd.action().equals(p.action()) &&
          (reverse
            ? cmd.original().equals(p.original())
            : cmd.document().equals(p.document()) && Long.parseLong(cmd.amount()) == p.amount())
      );
      return p;
    }
    LocalDate day = LocalDate.now(ZoneId.of("Asia/Tokyo"));
    ledger.guard(day);
    String doc = cmd.document();
    long amount;
    boolean repay = cmd.action().equals("REPAY");
    boolean incoming = cmd.action().equals("COLLECT");
    if (reverse) {
      var originals = payments(
        "WHERE id=? AND original IS NULL AND NOT EXISTS(SELECT 1 FROM settlement WHERE original=?)",
        cmd.original(),
        cmd.original()
      );
      require(originals.size() == 1);
      var old = originals.getFirst();
      doc = old.document();
      amount = old.amount();
      require(
        !old.action().equals("REPAY") &&
          !db.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM settlement WHERE document=? AND action='REPAY')",
            Boolean.class,
            doc
          )
      );
      incoming = old.action().equals("PAY");
    } else amount = Long.parseLong(cmd.amount());
    require(
      !db.queryForObject(
        "SELECT EXISTS(SELECT 1 FROM logistics_doc d JOIN import_contract c ON d.source=c.order_no WHERE d.number=?)",
        Boolean.class,
        doc
      )
    );
    Item item = ledger.item(doc);
    if (repay) require(item.account().equals("AR") && amount == item.refund());
    else if (!reverse) require(
      item.account().equals(incoming ? "AR" : "AP") && amount <= item.outstanding()
    );
    if (!incoming) require(balance("BANK").compareTo(BigDecimal.valueOf(amount)) >= 0);
    long id = db.queryForObject(
      """
      INSERT INTO settlement(actor,request_key,action,document,amount,original,business_date)
      VALUES(?,?,?,?,?,?,?) RETURNING id
      """,
      Long.class,
      actor,
      cmd.key(),
      cmd.action(),
      doc,
      amount,
      cmd.original(),
      day
    );
    var entry = new Entry(null, id, doc, item.sku(), item.serial(), item.partner(), day, actor);
    long offset = reverse && !incoming ? Math.min(item.refund(), amount) : 0;
    if (offset > 0) ledger.write(entry, "REFUND_OFFSET", "REFUND", "BANK", offset, 0);
    if (amount > offset) ledger.write(
      entry,
      cmd.action(),
      incoming ? "BANK" : repay ? "REFUND" : item.account(),
      incoming ? item.account() : "BANK",
      amount - offset,
      0
    );
    return new Payment(id, cmd.action(), doc, amount, cmd.original());
  }

  @GetMapping
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Map<String, Object> view(JwtAuthenticationToken who) {
    var accounts = db.queryForList(
      "SELECT code,name,balance::text FROM account_balances ORDER BY code"
    );
    var reports = db.queryForMap(
      """
      SELECT sum(greatest(balance,0))::text AS debit,sum(greatest(-balance,0))::text AS credit,
      sum(balance) FILTER(WHERE code IN ('BANK','AR','GOODS','WIP','FIXED'))::text AS assets,
      (-sum(balance) FILTER(WHERE code IN ('AP','REFUND')))::text AS liabilities,
      (-sum(balance) FILTER(WHERE code IN ('SALES','COST')))::text AS gross,
      (-sum(balance) FILTER(WHERE code IN ('SALES','COST','GAIN','LOSS','DEPR')))::text AS profit,
      (SELECT coalesce(sum(CASE WHEN j.debit='BANK' THEN j.amount ELSE -j.amount END),0)::text FROM journal j WHERE settlement_id IS NOT NULL AND 'BANK' IN (j.debit,j.credit)) AS cash,
      (SELECT coalesce(sum(CASE WHEN j.debit='BANK' THEN j.amount ELSE -j.amount END),0)::text FROM journal j JOIN open_items i USING(document) WHERE j.settlement_id IS NOT NULL AND 'BANK' IN (j.debit,j.credit) AND i.account='AR') AS receipts,
      (SELECT coalesce(sum(CASE WHEN j.credit='BANK' THEN j.amount ELSE -j.amount END),0)::text FROM journal j JOIN open_items i USING(document) WHERE j.settlement_id IS NOT NULL AND 'BANK' IN (j.debit,j.credit) AND i.account='AP') AS payments
      FROM account_balances
      """
    );
    return Map.of(
      "login",
      login(who),
      "accounts",
      accounts,
      "reports",
      reports,
      "closed",
      db.queryForObject("SELECT closed_through::text FROM accounting_period", String.class),
      "items",
      db.queryForList(
        "SELECT document,partner,sku,account,outstanding::text,refund::text, EXISTS(SELECT 1 FROM logistics_doc d JOIN import_contract c ON d.source=c.order_no WHERE d.number=document) AS imported FROM open_items ORDER BY document"
      ),
      "stock",
      db.queryForList(
        "SELECT sku,serial,quantity::text,valuation::text FROM stock_value ORDER BY sku,serial"
      ),
      "payments",
      db.queryForList(
        """
        SELECT s.id,s.document,EXISTS(SELECT 1 FROM import_payment p WHERE p.payment=s.id) AS imported,s.action,s.business_date,s.amount::text,s.original,r.id AS reversed_by
        FROM settlement s LEFT JOIN settlement r ON s.id=r.original ORDER BY s.id DESC
        """
      ),
      "journal",
      db.queryForList(
        """
        SELECT j.id,j.business_date,j.kind,j.debit,j.credit,j.amount::text,j.document,j.actor,j.event_id,j.settlement_id,
        j.sku,j.serial,e.number,e.source,sc.cause,sc.original,sc.approved_by
        FROM journal j LEFT JOIN logistics_event e ON e.id=j.event_id LEFT JOIN stock_count sc ON sc.number=e.number
        ORDER BY j.id DESC
        """
      )
    );
  }
}
