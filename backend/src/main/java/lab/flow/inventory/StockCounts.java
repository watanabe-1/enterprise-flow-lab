package lab.flow.inventory;

import static lab.flow.inventory.LogisticsService.*;

import java.time.*;
import java.util.*;
import lab.flow.catalog.ProductAvailability;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
class StockCounts {

  record Command(
    String action,
    UUID key,
    String ref,
    Integer found,
    String warehouse,
    String bin,
    String sku,
    String serial,
    String previousSerial,
    Boolean confirmed,
    List<String> bins,
    Long quantity,
    String cause,
    String evidence,
    String paired,
    String original
  ) {}

  private final JdbcTemplate db;
  private final StockGate gate;
  private final ProductAvailability products;
  private final JsonMapper json;

  StockCounts(JdbcTemplate db, StockGate gate, ProductAvailability products, JsonMapper json) {
    this.db = db;
    this.gate = gate;
    this.products = products;
    this.json = json;
  }

  record Ticket(Command c, String login, String payload, OffsetDateTime time) {}

  @Transactional
  public Result execute(Command c, String login) {
    String payload = json.writeValueAsString(c);
    db.queryForObject(
      "SELECT pg_advisory_xact_lock(hashtextextended(?,0))",
      Object.class,
      login + "/" + c.action() + "/" + c.key()
    );
    var previous = db.query(
      "SELECT number,current_state,payload=CAST(? AS jsonb) FROM logistics_event WHERE actor=? AND action=? AND request_key=?",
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
    var ticket = new Ticket(c, login, payload, OffsetDateTime.now(ZoneId.of("Asia/Tokyo")));
    return switch (c.action()) {
      case "SHORTAGE" -> report(ticket);
      case "REASSIGN" -> reassign(ticket);
      // ROUTES
      default -> throw new IllegalArgumentException();
    };
  }

  private Document sale(String number, String expected) {
    valid(has(number));
    var docs = db.query(
      "SELECT * FROM logistics_doc WHERE number=? AND kind='SALE' FOR UPDATE",
      (r, i) ->
        new Document(
          number,
          "SALE",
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
          0
        ),
      number
    );
    check(!docs.isEmpty() && expected.equals(docs.getFirst().state()));
    return docs.getFirst();
  }

  private Result report(Ticket t) {
    var c = t.c();
    var so = sale(c.ref(), "RESERVED");
    Line line = so.line();
    valid(c.found() != null && c.found() >= 0 && c.found() < line.quantity());
    long baseline = gate.open(line);
    gate.apply(line, line.quantity(), -line.quantity(), 0);
    db.update("UPDATE logistics_doc SET state='HOLD' WHERE number=?", so.number());
    String no = begin(t, line, baseline, null);
    return log(t, c.action(), no, line, "RESERVED", "FROZEN", line.quantity(), -line.quantity(), 0);
  }

  private String begin(Ticket t, Line line, long baseline, String batch) {
    var c = t.c();
    String no = "SC-" + db.queryForObject("SELECT nextval('stock_count_number')", Long.class);
    db.update(
      """
      INSERT INTO logistics_doc(number,kind,source,actor,warehouse,bin,sku,serial,quantity,state)
      VALUES(?,'COUNT',?,?,?,?,?,?,?,'FROZEN')
      """,
      no,
      c.ref(),
      t.login(),
      line.warehouse(),
      line.bin(),
      line.sku(),
      line.serial(),
      line.quantity()
    );
    db.update(
      """
      INSERT INTO stock_count(number,batch,origin,warehouse,bin,sku,serial,baseline,found) VALUES(?,?,?,?,?,?,?,?,?)
      """,
      no,
      batch == null ? no : batch,
      c.action(),
      line.warehouse(),
      line.bin(),
      line.sku(),
      line.serial(),
      baseline,
      c.found()
    );
    return no;
  }

  private Result log(
    Ticket t,
    String action,
    String number,
    Line l,
    String before,
    String after,
    long available,
    long reserved,
    long isolated
  ) {
    db.update(
      """
      INSERT INTO logistics_event(actor,action,request_key,payload,number,source,previous_state,current_state,business_date,occurred_at,
      warehouse,bin,sku,serial,waiting,isolated,available,reserved)
      VALUES(?,?,?,CAST(? AS jsonb),?,?,?,?,?,?,?,?,?,?,0,?,?,?)
      """,
      t.login(),
      action,
      t.c().key(),
      t.payload(),
      number,
      t.c().ref(),
      before,
      after,
      t.time().toLocalDate(),
      t.time(),
      l.warehouse(),
      l.bin(),
      l.sku(),
      l.serial(),
      isolated,
      available,
      reserved
    );
    return new Result(number, after);
  }

  private Result reassign(Ticket t) {
    var c = t.c();
    var so = sale(c.ref(), "HOLD");
    var old = so.line();
    valid(has(c.bin()) && !old.bin().equals(c.bin()));
    check(
      db.queryForObject(
        "SELECT EXISTS(SELECT 1 FROM logistics_doc WHERE source=? AND kind='COUNT' AND bin=? AND serial=?)",
        Boolean.class,
        c.ref(),
        old.bin(),
        old.serial()
      )
    );
    check(products.activeForRequest(old.sku()));
    check(
      db.queryForObject(
        "SELECT EXISTS(SELECT 1 FROM shelf WHERE warehouse=? AND bin=?)",
        Boolean.class,
        old.warehouse(),
        c.bin()
      )
    );
    String serial = c.serial() == null ? old.serial() : c.serial();
    if (!serial.equals(old.serial())) valid(
      Boolean.TRUE.equals(c.confirmed()) && old.serial().equals(c.previousSerial())
    );
    Line target = new Line(
      old.sku(),
      old.warehouse(),
      c.bin(),
      serial,
      old.quantity(),
      old.partner()
    );
    validateUnit(target, products.serialized(target.sku()));
    gate.open(target);
    gate.apply(target, -target.quantity(), target.quantity(), 0);
    db.update(
      "UPDATE logistics_doc SET bin=?,serial=?,state='RESERVED' WHERE number=?",
      target.bin(),
      serial,
      c.ref()
    );
    return log(
      t,
      c.action(),
      so.number(),
      target,
      "HOLD",
      "RESERVED",
      -target.quantity(),
      target.quantity(),
      0
    );
  }
}
