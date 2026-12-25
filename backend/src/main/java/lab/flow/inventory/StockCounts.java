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

  private final lab.flow.accounting.Ledger ledger;
  private final JdbcTemplate db;
  private final StockGate gate;
  private final ProductAvailability products;
  private final LogisticsService logistics;
  private final JsonMapper json;

  StockCounts(
    lab.flow.accounting.Ledger ledger,
    JdbcTemplate db,
    StockGate gate,
    ProductAvailability products,
    JsonMapper json,
    LogisticsService logistics
  ) {
    this.logistics = logistics;
    this.ledger = ledger;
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
      case "CYCLE", "SPOT" -> start(ticket);
      case "COUNT", "RECOUNT" -> record(ticket);
      case "RESOLVE" -> resolve(ticket);
      case "APPROVE" -> approve(ticket);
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
    long event = db.queryForObject(
      """
      INSERT INTO logistics_event(actor,action,request_key,payload,number,source,previous_state,current_state,business_date,occurred_at,
      warehouse,bin,sku,serial,waiting,isolated,available,reserved)
      VALUES(?,?,?,CAST(? AS jsonb),?,?,?,?,?,?,?,?,?,?,0,?,?,?)
      RETURNING id
      """,
      Long.class,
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
    if (
      action.equals("APPROVE") &&
      t.c().action().equals("APPROVE") &&
      !db.queryForObject(
        "SELECT paired IS NOT NULL FROM stock_count WHERE number=?",
        Boolean.class,
        number
      )
    ) ledger.logistics(
      event,
      action,
      number,
      l.sku(),
      l.serial(),
      null,
      available + isolated,
      null,
      t.time().toLocalDate(),
      t.login()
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

  private Result start(Ticket t) {
    Command c = t.c();
    valid(c.ref() == null && has(c.warehouse()) && has(c.sku()) && c.found() == null);
    check(products.known(c.sku()));
    String serial = c.serial() == null ? "" : c.serial();
    var bins = new TreeSet<String>();
    if (c.action().equals("SPOT")) {
      valid(has(c.bin()) && c.bins() == null);
      bins.add(c.bin());
    } else {
      valid(c.bins() != null && c.bins().size() >= 2 && c.bins().size() <= 50);
      for (String bin : c.bins()) valid(has(bin) && bins.add(bin));
    }
    String batch = null;
    int i = 0;
    for (String bin : bins) {
      check(
        db.queryForObject(
          "SELECT EXISTS(SELECT 1 FROM shelf WHERE warehouse=? AND bin=?)",
          Boolean.class,
          c.warehouse(),
          bin
        )
      );
      Line line = new Line(c.sku(), c.warehouse(), bin, serial, 1, null);
      validateUnit(line, products.serialized(line.sku()));
      long baseline = gate.open(line);
      String no = begin(t, line, baseline, batch);
      if (batch == null) batch = no;
      log(t, i == 0 ? c.action() : "CYCLE_" + i, no, line, null, "FROZEN", 0, 0, 0);
      i++;
    }
    return new Result(batch, "FROZEN");
  }

  record Count(
    String no,
    Line line,
    String state,
    long baseline,
    Long counted,
    Long recounted,
    String proposer,
    String cause,
    String paired,
    String original,
    long damaged
  ) {}

  private Count ticket(String number) {
    valid(has(number));
    var records = db.query(
      """
      SELECT s.*,d.state FROM stock_count s JOIN logistics_doc d USING(number)
      WHERE s.number=? AND closed_at IS NULL FOR UPDATE OF s,d
      """,
      (r, i) ->
        new Count(
          number,
          new Line(
            r.getString("sku"),
            r.getString("warehouse"),
            r.getString("bin"),
            r.getString("serial"),
            1,
            null
          ),
          r.getString("state"),
          r.getLong("baseline"),
          r.getObject("counted", Long.class),
          r.getObject("recounted", Long.class),
          r.getString("proposal_by"),
          r.getString("cause"),
          r.getString("paired"),
          r.getString("original"),
          r.getLong("damaged")
        ),
      number
    );
    check(records.size() == 1);
    return records.getFirst();
  }

  private Result record(Ticket t) {
    var c = t.c();
    Count count = ticket(c.ref());
    Line line = count.line();
    boolean initial = c.action().equals("COUNT");
    check(
      initial
        ? count.state().equals("FROZEN")
        : Set.of("RECOUNT", "DISPUTED").contains(count.state())
    );
    valid(c.quantity() != null && c.quantity() >= 0 && c.quantity() <= Integer.MAX_VALUE);
    if (!line.serial().isEmpty()) {
      valid(c.quantity() <= 1);
      if (c.quantity() == 1) {
        valid(line.serial().equals(c.serial()));
        db.queryForObject(
          "SELECT pg_advisory_xact_lock(hashtextextended(?,0))",
          Object.class,
          "scan/" + line.sku() + "/" + line.serial()
        );
        check(
          !db.queryForObject(
            """
            SELECT EXISTS(SELECT 1 FROM stock_count WHERE batch=(SELECT batch FROM stock_count WHERE number=?)
            AND number<>? AND coalesce(recounted,counted)=1)
            """,
            Boolean.class,
            count.no(),
            count.no()
          )
        );
      }
    }
    check(gate.lock(line) == count.baseline());
    long measured = c.quantity();
    String next = measured == count.baseline() ? "MATCHED" : "DIFFERENCE";
    if (initial && measured != count.baseline()) next = "RECOUNT";
    if (
      !initial &&
      !Objects.equals(count.recounted() == null ? count.counted() : count.recounted(), c.quantity())
    ) next = "DISPUTED";
    if (initial) db.update("UPDATE stock_count SET counted=? WHERE number=?", measured, count.no());
    else db.update("UPDATE stock_count SET recounted=? WHERE number=?", measured, count.no());
    db.update("UPDATE logistics_doc SET state=? WHERE number=?", next, count.no());
    return log(t, c.action(), count.no(), line, count.state(), next, 0, 0, 0);
  }

  private long difference(Count entry) {
    return (entry.recounted() == null ? entry.counted() : entry.recounted()) - entry.baseline();
  }

  private void updateState(Count current, String next) {
    check(
      db.update(
        "UPDATE logistics_doc SET state=? WHERE number=? AND state=?",
        next,
        current.no(),
        current.state()
      ) == 1
    );
  }

  private Result resolve(Ticket t) {
    Command c = t.c();
    valid(has(c.evidence()) && has(c.cause()) && has(c.ref()));
    boolean transfer = c.cause().equals("MISPLACED");
    valid(transfer ? has(c.paired()) : c.paired() == null);
    valid(c.cause().equals("OMISSION") ? has(c.original()) : c.original() == null);
    // Lock both investigations in number order; stock rows are taken in bin order.
    if (transfer && c.paired().compareTo(c.ref()) < 0) ticket(c.paired());
    Count current = ticket(c.ref());
    String state = current.state();
    check(Set.of("MATCHED", "DIFFERENCE").contains(state));
    long gap = difference(current);
    if (c.cause().equals("UNKNOWN")) {
      db.update(
        "UPDATE stock_count SET cause=?,evidence=? WHERE number=?",
        c.cause(),
        c.evidence(),
        current.no()
      );
      return log(t, c.action(), current.no(), current.line(), state, state, 0, 0, 0);
    }
    if (gap == 0 && Set.of("FALSE_ALARM", "MATCH").contains(c.cause())) {
      check(gate.lock(current.line()) == current.baseline());
      db.update(
        "UPDATE stock_count SET closed_at=?,cause=?,evidence=?,proposal_by=? WHERE number=?",
        t.time(),
        c.cause(),
        c.evidence(),
        t.login(),
        current.no()
      );
      updateState(current, "CLOSED");
      return log(t, c.action(), current.no(), current.line(), state, "CLOSED", 0, 0, 0);
    }
    if (transfer) {
      Count other = ticket(c.paired());
      Line a = current.line(),
        b = other.line();
      check(gap < 0 && other.state().equals("DIFFERENCE") && difference(other) == -gap);
      check(
        a.sku().equals(b.sku()) &&
          a.warehouse().equals(b.warehouse()) &&
          a.serial().equals(b.serial()) &&
          !a.bin().equals(b.bin())
      );
      propose(other, t, current.no());
      log(t, "PAIR", other.no(), b, other.state(), "REVIEW", 0, 0, 0);
    } else if (c.cause().equals("DAMAGE") || c.cause().equals("OMISSION")) {
      Line l = current.line();
      long delta = gap;
      if (c.cause().equals("DAMAGE")) {
        valid(c.quantity() != null && c.quantity() > 0);
        check(gap == 0 && c.quantity() <= current.baseline());
        delta = -c.quantity();
      } else {
        check(
          gap != 0 &&
            db.queryForObject(
              """
              SELECT EXISTS(SELECT 1 FROM logistics_doc WHERE number=? AND kind='ADJUSTMENT' AND state='PROPOSED'
              AND warehouse=? AND bin=? AND sku=? AND serial=? AND quantity=?)
              """,
              Boolean.class,
              c.original(),
              l.warehouse(),
              l.bin(),
              l.sku(),
              l.serial(),
              gap
            )
        );
      }
      check(
        db.queryForObject(
          "SELECT available+?>=0 FROM inventory_balance WHERE warehouse=? AND bin=? AND sku=? AND serial=?",
          Boolean.class,
          delta,
          l.warehouse(),
          l.bin(),
          l.sku(),
          l.serial()
        )
      );
      db.update(
        "UPDATE stock_count SET original=?,damaged=? WHERE number=?",
        c.original(),
        c.original() == null ? c.quantity() : null,
        current.no()
      );
    } else {
      check(c.cause().equals("LOSS") && gap < 0);
    }
    propose(current, t, c.paired());
    return log(t, c.action(), current.no(), current.line(), state, "REVIEW", 0, 0, 0);
  }

  private void propose(Count entry, Ticket t, String paired) {
    db.update(
      "UPDATE stock_count SET cause=?,evidence=?,proposal_by=?,paired=? WHERE number=?",
      t.c().cause(),
      t.c().evidence(),
      t.login(),
      paired,
      entry.no()
    );
    updateState(entry, "REVIEW");
  }

  private Result approve(Ticket t) {
    var c = t.c();
    valid(has(c.ref()));
    // Pair references never change once proposed.
    var links = db.queryForList(
      "SELECT paired FROM stock_count WHERE number=? AND closed_at IS NULL AND proposal_by IS NOT NULL",
      String.class,
      c.ref()
    );
    check(!links.isEmpty());
    String link = links.getFirst();
    if (link != null && link.compareTo(c.ref()) < 0) ticket(link);
    Count row = ticket(c.ref());
    check(row.state().equals("REVIEW") && Objects.equals(link, row.paired()));
    permitted(!t.login().equals(row.proposer()));
    if (link != null) {
      Count target = ticket(link);
      check(
        difference(row) < 0 && row.no().equals(target.paired()) && target.state().equals("REVIEW")
      );
      permitted(!t.login().equals(target.proposer()));
      var pair = new ArrayList<>(List.of(row, target));
      pair.sort(Comparator.comparing(v -> v.line().bin()));
      for (Count item : pair) check(gate.lock(item.line()) == item.baseline());
      close(row, t, "APPROVE");
      close(target, t, "TRANSFER_IN");
    } else {
      if (row.original() != null) {
        var actors = db.queryForList(
          "SELECT actor FROM logistics_doc WHERE number=? AND state='PROPOSED' FOR UPDATE",
          String.class,
          row.original()
        );
        check(actors.size() == 1);
        permitted(!actors.getFirst().equals(t.login()));
        if (difference(row) > 0) {
          check(products.activeForRequest(row.line().sku()));
          logistics.ensureNewUnit(row.line());
        }
        db.update("UPDATE logistics_doc SET state='ADJUSTED' WHERE number=?", row.original());
        log(t, "POST_ORIGINAL", row.original(), row.line(), "PROPOSED", "ADJUSTED", 0, 0, 0);
      }
      check(gate.lock(row.line()) == row.baseline());
      close(row, t, "APPROVE");
    }
    return new Result(row.no(), "CLOSED");
  }

  private void close(Count entry, Ticket t, String action) {
    long isolated = entry.damaged();
    long change = difference(entry) - isolated;
    gate.apply(entry.line(), change, 0, isolated);
    db.update(
      "UPDATE stock_count SET approved_by=?,closed_at=? WHERE number=?",
      t.login(),
      t.time(),
      entry.no()
    );
    updateState(entry, "CLOSED");
    log(t, action, entry.no(), entry.line(), entry.state(), "CLOSED", change, 0, isolated);
  }
}
