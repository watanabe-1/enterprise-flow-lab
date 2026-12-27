package lab.flow.accounting;

import java.math.*;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@Service
public class Ledger {

  private final JdbcTemplate db;

  public Ledger(JdbcTemplate db) {
    this.db = db;
  }

  static void require(boolean condition) {
    if (!condition) throw new ResponseStatusException(HttpStatus.CONFLICT);
  }

  static void valid(boolean condition) {
    if (!condition) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
  }

  void guard(LocalDate date) {
    require(
      date.isAfter(
        db.queryForObject(
          "SELECT closed_through FROM accounting_period WHERE singleton FOR UPDATE",
          LocalDate.class
        )
      )
    );
  }

  record Entry(
    Long event,
    Long payment,
    String document,
    String sku,
    String serial,
    String partner,
    LocalDate date,
    String actor
  ) {}

  void write(Entry e, String kind, String debit, String credit, long amount, long units) {
    require(amount > 0);
    db.update(
      """
      INSERT INTO journal(event_id,settlement_id,kind,document,sku,serial,partner,business_date,actor,debit,credit,amount,units)
      VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
      """,
      e.event(),
      e.payment(),
      kind,
      e.document(),
      e.sku(),
      e.serial(),
      e.partner(),
      e.date(),
      e.actor(),
      debit,
      credit,
      amount,
      units
    );
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void requireValuedParts(String product, String component) {
    for (String sku : new TreeSet<>(List.of(product, component))) require(mode(sku, true));
  }

  private boolean mode(String sku, boolean valued) {
    db.update(
      "INSERT INTO accounting_mode(sku,valued) VALUES(?,?) ON CONFLICT DO NOTHING",
      sku,
      valued
    );
    return Boolean.TRUE.equals(
      db.queryForObject(
        "SELECT valued FROM accounting_mode WHERE sku=? FOR UPDATE",
        Boolean.class,
        sku
      )
    );
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void logistics(
    long event,
    String action,
    String number,
    String sku,
    String serial,
    String partner,
    long quantity,
    Long price,
    LocalDate date,
    String actor
  ) {
    boolean trade = action.equals("ORDER") || action.equals("SALE");
    valid(price == null || (trade && price > 0 && price <= 100000000L));
    if (trade) {
      require(mode(sku, price != null) == (price != null));
      if (price != null) db.update("INSERT INTO trade_price VALUES(?,?)", number, price);
      return;
    }
    if (
      !Set.of("ACCEPT", "SHIP", "RETURN", "ADJUST", "AUTHORIZE", "APPROVE").contains(action)
    ) return;
    if (!mode(sku, false) || action.equals("ADJUST")) return;
    guard(date);
    Entry e = new Entry(event, null, number, sku, serial, partner, date, actor);
    switch (action) {
      case "ACCEPT" -> write(e, "PURCHASE", "GOODS", "AP", value(number, quantity), quantity);
      case "SHIP" -> {
        long cost = cost(e, quantity);
        write(e, "SALE", "AR", "SALES", value(number, quantity), 0);
        write(e, "ISSUE", "COST", "GOODS", cost, -quantity);
      }
      case "RETURN" -> returned(e, quantity);
      case "AUTHORIZE", "APPROVE" -> {
        if (quantity < 0) write(e, "LOSS", "LOSS", "GOODS", cost(e, -quantity), quantity);
        else if (quantity > 0) write(
          e,
          "GAIN",
          "GOODS",
          "GAIN",
          average(e, quantity, false),
          quantity
        );
      }
      default -> throw new IllegalStateException();
    }
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public long manufacture(
    long issue,
    long completion,
    String number,
    String material,
    String product,
    String partner,
    int consumed,
    int quantity,
    long labor,
    long overhead,
    LocalDate date,
    String actor
  ) {
    requireValuedParts(product, material);
    guard(date);
    Entry input = new Entry(issue, null, number, material, "", null, date, actor);
    long amount = cost(input, consumed);
    require(amount <= Long.MAX_VALUE - labor - overhead);
    write(input, "MATERIAL", "COST", "GOODS", amount, -consumed);
    Entry fee = new Entry(completion, null, number, product, "", partner, date, actor);
    write(fee, "PURCHASE", "COST", "AP", labor + overhead, 0);
    Entry output = new Entry(completion, null, number, product, "", null, date, actor);
    write(output, "FINISH", "GOODS", "COST", amount + labor + overhead, quantity);
    return amount;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public long capitalize(long event, String document, String sku, LocalDate day, String actor) {
    require(mode(sku, false));
    guard(day);
    var entry = new Entry(event, null, document, sku, "", null, day, actor);
    long value = cost(entry, 1);
    write(entry, "CAPITALIZE", "FIXED", "GOODS", value, -1);
    return value;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public long subcontract(
    long event,
    String document,
    String sku,
    String supplier,
    int units,
    long material,
    long fee,
    LocalDate day,
    String actor
  ) {
    guard(day);
    var entry = new Entry(event, null, document, sku, "", null, day, actor);
    if (units < 0) {
      long amount = cost(entry, -units);
      write(entry, "SUPPLY", "WIP", "GOODS", amount, units);
      return amount;
    }
    require(material > 0 && material <= Long.MAX_VALUE - fee);
    var charge = new Entry(event, null, document, sku, "", supplier, day, actor);
    write(charge, "PURCHASE", "WIP", "AP", fee, 0);
    write(entry, "FINISH", "GOODS", "WIP", material + fee, units);
    return material;
  }

  private long value(String number, long quantity) {
    return Math.multiplyExact(
      quantity,
      db.queryForObject(
        "SELECT p.unit_price FROM logistics_doc d JOIN trade_price p ON d.source=p.number WHERE d.number=?",
        Long.class,
        number
      )
    );
  }

  static long portion(long amount, long count, long total) {
    require(total > 0 && count > 0);
    return BigDecimal.valueOf(amount)
      .multiply(BigDecimal.valueOf(count))
      .divide(BigDecimal.valueOf(total), 0, RoundingMode.HALF_UP)
      .longValueExact();
  }

  private long cost(Entry e, long quantity) {
    return average(e, quantity, true);
  }

  private long average(Entry e, long quantity, boolean issue) {
    var rows = db.query(
      "SELECT quantity,valuation FROM stock_value WHERE sku=? AND serial=?",
      (r, i) -> {
        long available = r.getLong(1);
        require(available > 0 && (!issue || available >= quantity));
        return portion(r.getLong(2), quantity, available);
      },
      e.sku(),
      e.serial()
    );
    require(rows.size() == 1);
    return rows.getFirst();
  }

  private void returned(Entry receipt, long quantity) {
    String gi = db.queryForObject(
      "SELECT source FROM logistics_doc WHERE number=?",
      String.class,
      receipt.document()
    );
    Entry e = new Entry(
      receipt.event(),
      null,
      gi,
      receipt.sku(),
      receipt.serial(),
      receipt.partner(),
      receipt.date(),
      receipt.actor()
    );
    long sales = value(gi, quantity);
    long outstanding = item(gi).outstanding();
    long offset = Math.min(outstanding, sales);
    if (offset > 0) write(e, "RETURN", "SALES", "AR", offset, 0);
    if (sales > offset) write(e, "REFUND", "SALES", "REFUND", sales - offset, 0);
    long restored = db.queryForObject(
      """
      SELECT -sum(units),sum(CASE WHEN kind='ISSUE' THEN amount ELSE -amount END),
      max(amount) FILTER (WHERE kind='ISSUE'),-min(units)
      FROM journal WHERE document=? AND kind IN ('ISSUE','RESTORE')
      """,
      (r, i) -> {
        long remaining = r.getLong(1);
        require(remaining >= quantity);
        if (remaining == quantity) return r.getLong(2);
        return Math.min(
          r.getLong(2) - (remaining - quantity),
          portion(r.getLong(3), quantity, r.getLong(4))
        );
      },
      gi
    );
    write(e, "RESTORE", "GOODS", "COST", restored, quantity);
  }

  record Item(
    String account,
    String sku,
    String serial,
    String partner,
    long outstanding,
    long refund
  ) {}

  Item item(String document) {
    var rows = db.query(
      "SELECT account,sku,serial,partner,outstanding,refund FROM open_items WHERE document=?",
      (r, i) ->
        new Item(
          r.getString(1),
          r.getString(2),
          r.getString(3),
          r.getString(4),
          r.getLong(5),
          r.getLong(6)
        ),
      document
    );
    require(rows.size() == 1);
    return rows.getFirst();
  }
}
