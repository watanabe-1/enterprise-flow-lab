package lab.flow.accounting;

import java.time.*;
import java.util.*;
import lab.flow.calendar.BusinessCalendar;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;

@RestController
class Billing {

  private final JdbcTemplate db;

  Billing(JdbcTemplate db) {
    this.db = db;
  }

  @GetMapping("/api/accounting/bills")
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Map<String, Object> bills(@RequestParam String month) {
    var period = MonthClosing.parse(month);
    Ledger.valid(period.getYear() >= 1970 && period.getYear() < 2100);
    var end = period.atEndOfMonth();
    var due = BusinessCalendar.payment(period);
    boolean closed = db.queryForObject(
      "SELECT closed_through>=? FROM accounting_period WHERE singleton",
      Boolean.class,
      end
    );
    var lines = db.queryForList(
      """
      WITH detail AS (
      SELECT j.partner,CASE WHEN j.kind='PURCHASE' THEN 'AP' ELSE 'AR' END AS account,
      j.business_date,j.document,j.sku,e.number AS reference,
      sum(CASE WHEN j.debit='SALES' THEN -j.amount ELSE j.amount END) AS net
      FROM journal j JOIN logistics_event e ON e.id=j.event_id
      WHERE j.business_date BETWEEN ? AND ? AND j.kind IN ('PURCHASE','SALE','RETURN','REFUND')
      GROUP BY j.partner,2,j.business_date,j.document,j.sku,e.number
      )
      SELECT partner,account,business_date,document,sku,reference,net::text AS amount,
      (sum(net) OVER(PARTITION BY partner,account))::text AS total
      FROM detail ORDER BY partner,account,business_date,document,reference
      """,
      period.atDay(1),
      end
    );
    return Map.of(
      "month",
      month,
      "closed",
      closed,
      "due",
      due == null ? "" : due.toString(),
      "lines",
      lines
    );
  }
}
