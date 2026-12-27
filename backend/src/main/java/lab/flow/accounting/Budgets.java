package lab.flow.accounting;

import static lab.flow.accounting.Ledger.*;

import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/budgets")
class Budgets {

  private final JdbcTemplate db;
  private static final ZoneId TOKYO = ZoneId.of("Asia/Tokyo");

  Budgets(JdbcTemplate db) {
    this.db = db;
  }

  record Command(
    String action,
    UUID key,
    String month,
    String sales,
    String cost,
    String gain,
    String loss,
    String depr
  ) {}

  private long amount(String value) {
    valid(value != null && value.matches("0|[1-9][0-9]{0,14}"));
    return Long.parseLong(value);
  }

  private YearMonth period(String value) {
    var month = MonthClosing.parse(value);
    valid(month.getYear() >= 1970 && month.getYear() <= 2099);
    return month;
  }

  @PostMapping
  @Transactional
  public Map<String, String> confirm(@RequestBody Command cmd, JwtAuthenticationToken user) {
    valid("CONFIRM".equals(cmd.action()) && cmd.key() != null);
    var start = period(cmd.month()).atDay(1);
    String actor = user.getToken().getClaimAsString("preferred_username");
    long sales = amount(cmd.sales()),
      cost = amount(cmd.cost()),
      gain = amount(cmd.gain()),
      loss = amount(cmd.loss()),
      depr = amount(cmd.depr());
    db.update(
      """
      INSERT INTO monthly_budget(period_start,actor,request_key,sales,cost,gain,loss,depr)
      SELECT ?::date,?,?,?,?,?,?,? WHERE ?::date>(clock_timestamp() AT TIME ZONE 'Asia/Tokyo')::date
      ON CONFLICT DO NOTHING
      """,
      start,
      actor,
      cmd.key(),
      sales,
      cost,
      gain,
      loss,
      depr,
      start
    );
    require(
      db.queryForObject(
        """
        SELECT EXISTS(SELECT 1 FROM monthly_budget WHERE period_start=? AND actor=? AND request_key=?
         AND (sales,cost,gain,loss,depr)=(?,?,?,?,?))
        """,
        Boolean.class,
        start,
        actor,
        cmd.key(),
        sales,
        cost,
        gain,
        loss,
        depr
      )
    );
    return Map.of("number", cmd.month() + " の予算");
  }

  @GetMapping
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Map<String, Object> report(
    @RequestParam(required = false) String month,
    JwtAuthenticationToken user
  ) {
    var now = YearMonth.now(TOKYO);
    var selected = month == null ? now : period(month);
    var start = selected.atDay(1);
    var rows = db.queryForList(
      """
      SELECT a.code,a.name,b.actor,b.confirmed_at,b.amount::text AS budget,
      coalesce(t.amount,0)::text AS actual,(coalesce(t.amount,0)-b.amount)::text AS variance
      FROM ledger_account a LEFT JOIN monthly_budget_line b ON b.code=a.code AND b.period_start=?
      LEFT JOIN (SELECT code,sum(amount) AS amount FROM monthly_actual_line WHERE period_start=? GROUP BY code) t ON t.code=a.code
      WHERE a.code IN ('SALES','COST','GAIN','LOSS','DEPR')
      ORDER BY CASE a.code WHEN 'SALES' THEN 1 WHEN 'COST' THEN 2 WHEN 'DEPR' THEN 3 WHEN 'GAIN' THEN 4 ELSE 5 END
      """,
      start,
      start
    );
    var details = db.queryForList(
      """
      SELECT l.id::text AS entry,l.document,l.business_date,l.kind,l.code,l.amount::text,d.name AS debit,c.name AS credit
      FROM monthly_actual_line l JOIN ledger_account d ON d.code=l.debit JOIN ledger_account c ON c.code=l.credit
      WHERE l.period_start=? ORDER BY l.business_date,l.id
      """,
      start
    );
    return Map.of(
      "login",
      user.getToken().getClaimAsString("preferred_username"),
      "month",
      selected.toString(),
      "next",
      now.plusMonths(1).toString(),
      "editable",
      selected.isAfter(now) && rows.getFirst().get("budget") == null,
      "closed",
      db.queryForObject(
        "SELECT closed_through>=? FROM accounting_period WHERE singleton",
        Boolean.class,
        selected.atEndOfMonth()
      ),
      "rows",
      rows,
      "details",
      details
    );
  }
}
