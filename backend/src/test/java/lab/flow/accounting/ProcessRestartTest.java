package lab.flow.accounting;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "CLOSE_PROBE", matches = "interrupt|resume")
class ProcessRestartTest {

  @Autowired
  JdbcTemplate db;

  @Autowired
  DailyCloseJob job;

  @Autowired
  CloseSnapshot snapshot;

  @Autowired
  ClosingReport report;

  @Autowired
  TransactionTemplate tx;

  @Test
  void restartInAnotherProcess() throws Exception {
    assertThat(db.queryForObject("SELECT current_database()", String.class)).startsWith("phase4_");
    assertThat(
      db.queryForObject("SELECT count(*) FROM journal WHERE sku='CLOSE-LAB'", Integer.class)
    ).isEqualTo(7);
    LocalDate end = LocalDate.of(2024, 2, 29);
    boolean first = "interrupt".equals(System.getenv("CLOSE_PROBE"));
    tx.executeWithoutResult(s -> assertThat(snapshot.capture(end, "probe")).isEqualTo(first));
    if (first) {
      db.execute(
        "ALTER TABLE close_line ADD CONSTRAINT pause_day CHECK(day<>DATE '2024-02-12') NOT VALID"
      );
      try {
        assertThatThrownBy(() -> job.run(end))
          .isInstanceOf(IllegalStateException.class)
          .hasMessage("Daily close interrupted");
      } finally {
        db.execute("ALTER TABLE close_line DROP CONSTRAINT pause_day");
      }
    }
    assertThat(
      db.queryForObject("SELECT count(*) FROM close_day WHERE period_end=?", Integer.class, end)
    ).isEqualTo(11);
    if (!first) {
      job.run(end);
      assertThat(report.problems(end)).isEmpty();
      assertThat(
        db.queryForObject("SELECT count(*) FROM close_day WHERE period_end=?", Integer.class, end)
      ).isEqualTo(29);
      assertThat(
        db.queryForObject("SELECT sum(turnover) FROM close_day WHERE period_end=?", Long.class, end)
      ).isEqualTo(41000L);
    }
  }
}
