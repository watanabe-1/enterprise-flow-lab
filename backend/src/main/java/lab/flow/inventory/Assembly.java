package lab.flow.inventory;

import static lab.flow.inventory.LogisticsService.*;

import java.time.*;
import java.util.*;
import lab.flow.accounting.Ledger;
import lab.flow.catalog.ProductAvailability;
import lab.flow.partners.PartnerDirectory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class Assembly {

  private final StockGate gate;
  private final ProductAvailability products;
  private final PartnerDirectory partners;
  private final Ledger ledger;
  private final JdbcTemplate db;

  Assembly(
    StockGate gate,
    ProductAvailability products,
    PartnerDirectory partners,
    Ledger ledger,
    JdbcTemplate db
  ) {
    this.gate = gate;
    this.products = products;
    this.partners = partners;
    this.ledger = ledger;
    this.db = db;
  }

  public void registerParts(String product, String component) {
    validate(product, component);
    ledger.requireValuedParts(product, component);
  }

  public void validate(String product, String component) {
    check(!product.equals(component));
    for (String sku : new TreeSet<>(List.of(product, component)))
      check(products.activeForRequest(sku) && !products.serialized(sku));
  }

  public void site(String partner, String warehouse, String bin, LocalDate date) {
    partners.requireActive(partner, "SUPPLIER", date);
    check(
      db.queryForObject(
        "SELECT EXISTS(SELECT 1 FROM shelf WHERE warehouse=? AND bin=?)",
        Boolean.class,
        warehouse,
        bin
      )
    );
  }

  private long move(
    Line line,
    String action,
    String number,
    String actor,
    UUID key,
    LocalDate date
  ) {
    gate.apply(line, line.quantity(), 0, 0);
    return db.queryForObject(
      """
      INSERT INTO logistics_event(actor,action,request_key,payload,number,current_state,business_date,occurred_at,
        warehouse,bin,sku,serial,waiting,isolated,available,reserved)
      VALUES(?,?,?,'{}',?,'DONE',?,clock_timestamp(),?,?,?,'',0,0,?,0) RETURNING id
      """,
      Long.class,
      actor,
      action,
      key,
      number,
      date,
      line.warehouse(),
      line.bin(),
      line.sku(),
      line.quantity()
    );
  }

  public long capitalize(
    String number,
    String sku,
    String warehouse,
    String bin,
    String actor,
    UUID key,
    LocalDate day
  ) {
    check(products.activeForRequest(sku) && !products.serialized(sku));
    check(
      db.queryForObject(
        "SELECT EXISTS(SELECT 1 FROM shelf WHERE warehouse=? AND bin=?)",
        Boolean.class,
        warehouse,
        bin
      )
    );
    var line = new Line(sku, warehouse, bin, "", -1, null);
    gate.open(line);
    db.update(
      """
      INSERT INTO logistics_doc(number,kind,actor,warehouse,bin,sku,quantity,state)
      VALUES(?,'CAPITALIZE',?,?,?,?,1,'DONE')
      """,
      number,
      actor,
      warehouse,
      bin,
      sku
    );
    return move(line, "CAPITALIZE", number, actor, key, day);
  }

  public long subcontract(
    String document,
    String source,
    String partner,
    String warehouse,
    String bin,
    String sku,
    int units,
    long material,
    long fee,
    String actor,
    UUID key,
    LocalDate day
  ) {
    String action = units < 0 ? "SUPPLY" : "INSPECT";
    var line = new Line(sku, warehouse, bin, "", units, partner);
    gate.open(line);
    db.update(
      """
      INSERT INTO logistics_doc(number,kind,source,actor,partner_id,warehouse,bin,sku,quantity,state)
      VALUES(?,?,?,?,?,?,?,?,?,'DONE')
      """,
      document,
      action,
      source,
      actor,
      partner,
      warehouse,
      bin,
      sku,
      Math.abs(units)
    );
    long event = move(line, action, document, actor, key, day);
    return ledger.subcontract(event, document, sku, partner, units, material, fee, day, actor);
  }

  public long finish(
    String number,
    String product,
    String component,
    int consumed,
    int quantity,
    String partner,
    String warehouse,
    String bin,
    long labor,
    long overhead,
    String actor,
    UUID key,
    LocalDate date
  ) {
    // The order committed the supplier and products. Retirement blocks new plans only.
    var input = new Line(component, warehouse, bin, "", -consumed, null);
    var output = new Line(product, warehouse, bin, "", quantity, partner);
    var lines = new ArrayList<>(List.of(input, output));
    lines.sort(Comparator.comparing(Line::sku));
    for (Line line : lines) gate.open(line);
    db.update(
      """
      INSERT INTO logistics_doc(number,kind,actor,partner_id,warehouse,bin,sku,quantity,state)
      VALUES(?,'BUILD',?,?,?,?,?,?,'DONE')
      """,
      number,
      actor,
      partner,
      warehouse,
      bin,
      product,
      quantity
    );
    long issue = move(input, "CONSUME", number, actor, key, date);
    long completion = move(output, "BUILD", number, actor, key, date);
    return ledger.manufacture(
      issue,
      completion,
      number,
      component,
      product,
      partner,
      consumed,
      quantity,
      labor,
      overhead,
      date,
      actor
    );
  }
}
