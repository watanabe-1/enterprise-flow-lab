package lab.flow.inventory;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import lab.flow.catalog.ProductAvailability;
import lab.flow.partners.PartnerDirectory;
import lab.flow.purchasing.ApprovedRequests;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

@Service
class LogisticsService {

  private final lab.flow.accounting.Ledger ledger;
  private final JdbcTemplate db;
  private final StockGate gate;
  private final ProductAvailability products;
  private final PartnerDirectory partners;
  private final ApprovedRequests requests;
  private final JsonMapper json;

  LogisticsService(
    lab.flow.accounting.Ledger ledger,
    JdbcTemplate db,
    StockGate gate,
    ProductAvailability products,
    PartnerDirectory partners,
    ApprovedRequests requests,
    JsonMapper json
  ) {
    this.ledger = ledger;
    this.db = db;
    this.gate = gate;
    this.products = products;
    this.partners = partners;
    this.requests = requests;
    this.json = json;
  }

  record Command(
    String action,
    UUID key,
    String ref,
    String sku,
    String warehouse,
    String bin,
    String partner,
    Integer quantity,
    String serial,
    String reason,
    java.math.BigDecimal unitPrice
  ) {}

  record Result(String number, String state) {}

  record Line(
    String sku,
    String warehouse,
    String bin,
    String serial,
    int quantity,
    String partner
  ) {}

  record Document(
    String number,
    String kind,
    String state,
    String actor,
    Line line,
    int processed
  ) {}

  record Delta(int waiting, int isolated, int available, int reserved) {}

  static final Delta NONE = new Delta(0, 0, 0, 0);

  static void check(boolean ok) {
    if (!ok) throw new ResponseStatusException(HttpStatus.CONFLICT);
  }

  static void valid(boolean ok) {
    if (!ok) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
  }

  static void permitted(boolean ok) {
    if (!ok) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
  }

  static boolean has(String s) {
    return s != null && !s.isBlank() && s.length() <= 100;
  }

  static String serial(Command c) {
    return c.serial() == null ? "" : c.serial();
  }

  static int count(Command c) {
    valid(c.quantity() != null && c.quantity() > 0);
    return c.quantity();
  }

  static void validateUnit(Line line, boolean tracked) {
    valid(
      tracked
        ? has(line.serial()) &&
            line.serial().matches("[A-Z0-9-]{1,64}") &&
            Math.abs((long) line.quantity()) == 1
        : line.serial().isEmpty()
    );
  }

  private void location(Command c) {
    valid(has(c.warehouse()) && has(c.bin()));
    check(
      Boolean.TRUE.equals(
        db.queryForObject(
          "SELECT EXISTS(SELECT 1 FROM shelf WHERE warehouse=? AND bin=?)",
          Boolean.class,
          c.warehouse(),
          c.bin()
        )
      )
    );
  }

  private Document read(ResultSet r, int index) throws SQLException {
    return new Document(
      r.getString("number"),
      r.getString("kind"),
      r.getString("state"),
      r.getString("actor"),
      new Line(
        r.getString("sku"),
        r.getString("warehouse"),
        r.getString("bin"),
        r.getString("serial"),
        r.getInt("quantity"),
        r.getString("partner_id")
      ),
      r.getInt("processed")
    );
  }

  private Document lock(Command c, String kind) {
    valid(has(c.ref()));
    var rows = db.query(
      "SELECT * FROM logistics_doc WHERE number=? AND kind=? FOR UPDATE",
      this::read,
      c.ref(),
      kind
    );
    check(rows.size() == 1);
    return rows.getFirst();
  }

  private String create(
    String kind,
    String prefix,
    String ref,
    String login,
    Line line,
    String state,
    String reason
  ) {
    String number = kind.equals("ORDER")
      ? ref
      : prefix +
        db.queryForObject(
          "SELECT nextval(CAST(? AS regclass))",
          Long.class,
          switch (prefix) {
            case "GR-" -> "gr_number";
            case "GI-" -> "gi_number";
            default -> "logistics_number";
          }
        );
    db.update(
      """
      INSERT INTO logistics_doc(number,kind,source,request_no,actor,partner_id,warehouse,bin,sku,serial,quantity,state,reason)
      VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
      """,
      number,
      kind,
      kind.equals("ORDER") ? null : ref,
      kind.equals("ORDER") ? ref : null,
      login,
      line.partner(),
      line.warehouse(),
      line.bin(),
      line.sku(),
      line.serial(),
      line.quantity(),
      state,
      reason
    );
    return number;
  }

  private void transition(Document doc, String next, int add) {
    check(
      db.update(
        "UPDATE logistics_doc SET state=?,processed=processed+? WHERE number=? AND state=?",
        next,
        add,
        doc.number(),
        doc.state()
      ) == 1
    );
  }

  private boolean move(Line l, Delta d) {
    if (d.equals(NONE)) return true;
    gate.open(l);
    return (
      db.update(
        """
        UPDATE inventory_balance SET waiting=waiting+?,isolated=isolated+?,available=available+?,reserved=reserved+?
        WHERE warehouse=? AND bin=? AND sku=? AND serial=?
        AND waiting+?>=0 AND isolated+?>=0 AND available+?>=0 AND reserved+?>=0
        """,
        d.waiting(),
        d.isolated(),
        d.available(),
        d.reserved(),
        l.warehouse(),
        l.bin(),
        l.sku(),
        l.serial(),
        d.waiting(),
        d.isolated(),
        d.available(),
        d.reserved()
      ) == 1
    );
  }

  void ensureNewUnit(Line line) {
    if (line.serial().isEmpty()) return;
    db.queryForObject(
      "SELECT pg_advisory_xact_lock(hashtextextended(?,0))",
      Object.class,
      "unit/" + line.sku() + "/" + line.serial()
    );
    check(
      Boolean.FALSE.equals(
        db.queryForObject(
          """
          SELECT EXISTS(SELECT 1 FROM logistics_doc WHERE sku=? AND serial=?
            AND (kind='RECEIPT' OR (kind='ADJUSTMENT' AND quantity>0 AND state='ADJUSTED')))
          """,
          Boolean.class,
          line.sku(),
          line.serial()
        )
      )
    );
  }

  @Transactional
  public Result execute(Command c, String login) {
    valid(
      c.unitPrice() == null ||
        (c.unitPrice().scale() <= 0 &&
          c.unitPrice().signum() > 0 &&
          c.unitPrice().compareTo(java.math.BigDecimal.valueOf(100000000L)) <= 0)
    );
    valid(c.key() != null && has(c.action()));
    boolean newLine = Set.of("SALE", "ADJUST").contains(c.action());
    boolean placed = newLine || c.action().equals("ORDER");
    boolean unit = newLine || Set.of("RECEIVE", "RETURN").contains(c.action());
    valid(placed || (c.warehouse() == null && c.bin() == null));
    valid(unit || (c.serial() == null && c.quantity() == null));
    valid(newLine || c.action().equals("RETURN") || c.sku() == null);
    valid(Set.of("ORDER", "SALE", "RETURN").contains(c.action()) || c.partner() == null);
    valid(c.action().equals("ADJUST") || c.reason() == null);
    String payload = json.writeValueAsString(c);
    // Serialize only retries for this actor and action. A collision only adds waiting.
    db.queryForObject(
      "SELECT pg_advisory_xact_lock(hashtextextended(?,0))",
      Object.class,
      login + "/" + c.action() + "/" + c.key()
    );
    var previous = db.query(
      "SELECT number,current_state,jsonb_strip_nulls(payload)=jsonb_strip_nulls(CAST(? AS jsonb)) FROM logistics_event WHERE actor=? AND action=? AND request_key=?",
      (r, i) -> {
        check(r.getBoolean(3));
        return new Result(r.getString(1), r.getString(2));
      },
      payload,
      login,
      c.action(),
      c.key()
    );
    if (!previous.isEmpty()) return previous.getFirst();
    OffsetDateTime now = OffsetDateTime.now(ZoneId.of("Asia/Tokyo"));
    LocalDate date = now.toLocalDate();
    String number,
      state,
      prior = null;
    Line line;
    Delta delta = NONE;
    boolean moved = false;
    switch (c.action()) {
      case "ORDER" -> {
        valid(has(c.partner()) && has(c.ref()) && c.quantity() == null && c.sku() == null);
        var approved = requests.requireOwn(login, c.ref());
        check(products.activeForRequest(approved.sku()));
        partners.requireActive(c.partner(), "SUPPLIER", date);
        location(c);
        line = new Line(
          approved.sku(),
          c.warehouse(),
          c.bin(),
          "",
          approved.quantity(),
          c.partner()
        );
        state = "OPEN";
        number = create("ORDER", "", c.ref(), login, line, state, null);
      }
      case "RECEIVE" -> {
        var po = lock(c, "ORDER");
        int qty = count(c);
        Line item = po.line();
        check(qty <= item.quantity() - po.processed());
        line = new Line(item.sku(), item.warehouse(), item.bin(), serial(c), qty, item.partner());
        validateUnit(line, products.serialized(item.sku()));
        ensureNewUnit(line);
        transition(po, qty == item.quantity() - po.processed() ? "RECEIVED" : "PARTIAL", qty);
        state = "WAITING";
        number = create("RECEIPT", "GR-", po.number(), login, line, state, null);
        delta = new Delta(qty, 0, 0, 0);
      }
      case "ACCEPT", "REJECT", "STORE" -> {
        var gr = lock(c, "RECEIPT");
        line = gr.line();
        number = gr.number();
        prior = gr.state();
        int qty = line.quantity();
        boolean store = c.action().equals("STORE");
        check(prior.equals(store ? "CHECKED" : "WAITING"));
        state = store ? "STORED" : c.action().equals("ACCEPT") ? "CHECKED" : "REJECTED";
        if (store) delta = new Delta(-qty, 0, qty, 0);
        if (state.equals("REJECTED")) delta = new Delta(-qty, qty, 0, 0);
        transition(gr, state, 0);
      }
      case "SALE" -> {
        valid(c.ref() == null && has(c.partner()) && has(c.sku()));
        location(c);
        check(products.activeForRequest(c.sku()));
        partners.requireActive(c.partner(), "CUSTOMER", date);
        line = new Line(c.sku(), c.warehouse(), c.bin(), serial(c), count(c), c.partner());
        validateUnit(line, products.serialized(c.sku()));
        state = "NEW";
        number = create("SALE", "SO-", null, login, line, state, null);
      }
      case "RESERVE", "CANCEL" -> {
        var sale = lock(c, "SALE");
        number = sale.number();
        prior = sale.state();
        line = sale.line();
        int qty = line.quantity();
        boolean pending = prior.equals("NEW") || prior.equals("HOLD");
        if (c.action().equals("RESERVE")) {
          check(pending && products.activeForRequest(line.sku()));
          delta = new Delta(0, 0, -qty, qty);
          if (move(line, delta)) {
            moved = true;
            state = "RESERVED";
          } else {
            check(!prior.equals("HOLD"));
            delta = NONE;
            state = "HOLD";
          }
        } else {
          check(pending || Set.of("RESERVED", "PICKED", "PACKED").contains(prior));
          if (!pending) delta = new Delta(0, 0, qty, -qty);
          state = "CANCELLED";
        }
        transition(sale, state, 0);
      }
      case "PICK", "PACK", "SHIP" -> {
        var sale = lock(c, "SALE");
        prior = sale.state();
        line = sale.line();
        String required = switch (c.action()) {
          case "PICK" -> "RESERVED";
          case "PACK" -> "PICKED";
          default -> "PACKED";
        };
        check(prior.equals(required));
        state = switch (c.action()) {
          case "PICK" -> "PICKED";
          case "PACK" -> "PACKED";
          default -> "SHIPPED";
        };
        transition(sale, state, 0);
        number = sale.number();
        if (state.equals("SHIPPED")) {
          number = create("SHIPMENT", "GI-", sale.number(), login, line, state, null);
          delta = new Delta(0, 0, 0, -line.quantity());
        }
      }
      case "RETURN" -> {
        var shipment = lock(c, "SHIPMENT");
        int qty = count(c);
        var item = shipment.line();
        check(
          c.sku() != null &&
            item.sku().equals(c.sku()) &&
            item.serial().equals(serial(c)) &&
            item.partner().equals(c.partner())
        );
        check(qty <= item.quantity() - shipment.processed());
        line = new Line(
          item.sku(),
          item.warehouse(),
          item.bin(),
          item.serial(),
          qty,
          item.partner()
        );
        transition(
          shipment,
          qty == item.quantity() - shipment.processed() ? "RETURNED" : "PART_RETURNED",
          qty
        );
        state = "QUARANTINED";
        number = create("RETURN", "RT-", shipment.number(), login, line, state, null);
        delta = new Delta(0, qty, 0, 0);
      }
      case "RELEASE", "DEFECT" -> {
        var returned = lock(c, "RETURN");
        line = returned.line();
        number = returned.number();
        prior = returned.state();
        check(prior.equals("QUARANTINED"));
        if (c.action().equals("RELEASE")) {
          check(products.activeForRequest(line.sku()));
          delta = new Delta(0, -line.quantity(), line.quantity(), 0);
          state = "RESTOCKED";
        } else state = "DEFECTIVE";
        transition(returned, state, 0);
      }
      case "ADJUST" -> {
        valid(
          has(c.sku()) &&
            has(c.reason()) &&
            c.quantity() != null &&
            c.quantity() != 0 &&
            c.quantity() != Integer.MIN_VALUE &&
            c.ref() == null
        );
        location(c);
        boolean active = products.activeForRequest(c.sku());
        check(active || c.quantity() < 0);
        check(products.known(c.sku()));
        line = new Line(c.sku(), c.warehouse(), c.bin(), serial(c), c.quantity(), null);
        validateUnit(line, products.serialized(c.sku()));
        if (line.quantity() > 0) ensureNewUnit(line);
        state = "PROPOSED";
        number = create("ADJUSTMENT", "AD-", null, login, line, state, c.reason());
      }
      case "AUTHORIZE" -> {
        var doc = lock(c, "ADJUSTMENT");
        permitted(!doc.actor().equals(login));
        line = doc.line();
        number = doc.number();
        prior = doc.state();
        check(prior.equals("PROPOSED"));
        if (line.quantity() > 0) {
          check(products.activeForRequest(line.sku()));
          ensureNewUnit(line);
        }
        state = "ADJUSTED";
        transition(doc, state, 0);
        delta = new Delta(0, 0, line.quantity(), 0);
      }
      default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }
    if (Set.of("ACCEPT", "PICK", "PACK", "ADJUST").contains(c.action())) gate.open(line);
    if (!moved) check(move(line, delta));
    long event = db.queryForObject(
      """
      INSERT INTO logistics_event(actor,action,request_key,payload,number,source,previous_state,current_state,business_date,occurred_at,
      warehouse,bin,sku,serial,waiting,isolated,available,reserved)
      VALUES(?,?,?,CAST(? AS jsonb),?,?,?,?,?,?,?,?,?,?,?,?,?,?)
      RETURNING id
      """,
      Long.class,
      login,
      c.action(),
      c.key(),
      payload,
      number,
      c.ref(),
      prior,
      state,
      date,
      now,
      line.warehouse(),
      line.bin(),
      line.sku(),
      line.serial(),
      delta.waiting(),
      delta.isolated(),
      delta.available(),
      delta.reserved()
    );
    ledger.logistics(
      event,
      c.action(),
      number,
      line.sku(),
      line.serial(),
      line.partner(),
      line.quantity(),
      c.unitPrice() == null ? null : c.unitPrice().longValueExact(),
      date,
      login
    );
    return new Result(number, state);
  }
}
