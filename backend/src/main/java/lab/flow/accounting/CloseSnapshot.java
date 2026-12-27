package lab.flow.accounting;

import java.time.LocalDate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
class CloseSnapshot {

  private final JdbcTemplate db;

  CloseSnapshot(JdbcTemplate db) {
    this.db = db;
  }

  // Serialize the source cutoff with all ledger writers. No transaction spans the monthly job.
  @Transactional(propagation = Propagation.MANDATORY)
  public boolean capture(LocalDate end, String actor) {
    db.queryForObject(
      "SELECT closed_through FROM accounting_period WHERE singleton FOR UPDATE",
      LocalDate.class
    );
    if (
      db.queryForObject(
        "SELECT EXISTS(SELECT 1 FROM close_run WHERE period_end=?)",
        Boolean.class,
        end
      )
    ) return false;
    db.update(
      """
      INSERT INTO journal(event_id,kind,document,sku,serial,business_date,actor,debit,credit,amount,units)
      SELECT event_id,'DEPRECIATION',number,sku,'',period_end,?,'DEPR','FIXED',amount,0
      FROM depreciation_schedule WHERE period_end=?
      """,
      actor,
      end
    );
    int added = db.update(
      "INSERT INTO close_run(period_end,started_by) VALUES(?,?) ON CONFLICT DO NOTHING",
      end,
      actor
    );
    if (added == 0) return false;
    db.update(
      """
      INSERT INTO close_input(period_end,journal_id,business_date,debit,credit,amount,document,partner,sku,serial,units,event_id,settlement_id,kind)
      SELECT ?,id,business_date,debit,credit,amount,document,partner,sku,serial,units,event_id,settlement_id,kind
      FROM journal WHERE business_date<=?
      """,
      end,
      end
    );
    return true;
  }
}
