package lab.flow.accounting;

import static lab.flow.accounting.Ledger.*;

import java.math.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class Imports {

  private final JdbcTemplate db;
  private final Ledger ledger;

  public Imports(JdbcTemplate db, Ledger ledger) {
    this.db = db;
    this.ledger = ledger;
  }

  public void bind(String order, String actor, BigDecimal usd, BigDecimal rate) {
    long price = usd.multiply(rate).setScale(0, RoundingMode.HALF_UP).longValueExact();
    require(
      price > 0 &&
        db
          .queryForList(
            """
            SELECT d.number FROM logistics_doc d JOIN trade_price p USING(number)
            WHERE d.number=? AND d.kind='ORDER' AND d.actor=? AND d.processed=0 AND d.state='OPEN' AND p.unit_price=?
            FOR UPDATE OF d
            """,
            order,
            actor,
            price
          )
          .size() == 1
    );
    db.update("INSERT INTO import_contract VALUES(?,?,?)", order, usd, rate);
  }

  public void pay(String receipt, String actor, UUID key, BigDecimal rate, LocalDate date) {
    db.queryForObject(
      "SELECT pg_advisory_xact_lock(hashtextextended(?,0))",
      Object.class,
      "payment/" + actor + "/" + key
    );
    ledger.guard(date);
    var values = db.queryForList(
      """
      SELECT round(c.usd*d.quantity*?) FROM logistics_doc d JOIN import_contract c ON c.order_no=d.source
      WHERE d.number=? AND d.kind='RECEIPT' AND NOT EXISTS(SELECT 1 FROM settlement s WHERE s.document=d.number)
      """,
      BigDecimal.class,
      rate,
      receipt
    );
    require(values.size() == 1);
    var item = ledger.item(receipt);
    long booked = item.outstanding();
    BigDecimal paid = values.getFirst();
    require(
      item.account().equals("AP") &&
        booked > 0 &&
        paid.signum() > 0 &&
        paid.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) <= 0 &&
        db.queryForObject(
          "SELECT balance>=? FROM account_balances WHERE code='BANK'",
          Boolean.class,
          paid
        )
    );
    long amount = paid.longValueExact();
    long id = db.queryForObject(
      """
      INSERT INTO settlement(actor,request_key,action,document,amount,business_date)
      VALUES(?,?,'PAY',?,?,?) RETURNING id
      """,
      Long.class,
      actor,
      key,
      receipt,
      amount,
      date
    );
    var entry = new Entry(
      null,
      id,
      receipt,
      item.sku(),
      item.serial(),
      item.partner(),
      date,
      actor
    );
    ledger.write(entry, "PAY", "AP", "BANK", amount, 0);
    if (amount > booked) ledger.write(entry, "FX_LOSS", "LOSS", "AP", amount - booked, 0);
    if (amount < booked) ledger.write(entry, "FX_GAIN", "AP", "GAIN", booked - amount, 0);
    db.update("INSERT INTO import_payment VALUES(?,?,?,?)", receipt, id, rate, booked);
  }
}
