package lab.flow.accounting;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "CATALOG_WRITE_TESTS", matches = "true")
class ClosingTest {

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

  final LocalDate end = LocalDate.of(2024, 2, 29);
  boolean created;

  @BeforeEach
  void setup() {
    tx.executeWithoutResult(s -> {
      assertThat(db.queryForObject("SELECT count(*) FROM journal", Integer.class)).isZero();
      assertThat(db.queryForObject("SELECT count(*) FROM close_run", Integer.class)).isZero();
      new ResourceDatabasePopulator(new ClassPathResource("closing.sql")).execute(
        db.getDataSource()
      );
    });
    created = true;
  }

  @AfterEach
  void cleanup() {
    if (!created) return;
    tx.executeWithoutResult(s -> {
      for (String table : List.of("close_line", "close_day", "close_input", "close_run"))
        db.update("DELETE FROM " + table + " WHERE period_end=?", end);
      db.update("DELETE FROM journal WHERE sku='CLOSE-LAB'");
      db.update(
        "DELETE FROM settlement WHERE document IN(SELECT number FROM logistics_doc WHERE sku='CLOSE-LAB')"
      );
      db.update(
        "DELETE FROM trade_price WHERE number IN(SELECT number FROM logistics_doc WHERE sku='CLOSE-LAB')"
      );
      db.update("DELETE FROM logistics_event WHERE sku='CLOSE-LAB'");
      db.update("DELETE FROM inventory_balance WHERE sku='CLOSE-LAB'");
      db.update("DELETE FROM logistics_doc WHERE sku='CLOSE-LAB'");
      db.update("DELETE FROM product WHERE sku='CLOSE-LAB'");
    });
  }

  @Test
  void restartDaily() throws Exception {
    tx.executeWithoutResult(s -> {
      assertThat(snapshot.capture(end, "test")).isTrue();
      assertThat(snapshot.capture(end, "retry")).isFalse();
    });
    db.execute(
      "ALTER TABLE close_line ADD CONSTRAINT fail_daily CHECK(day<>DATE '2024-02-12') NOT VALID"
    );
    try {
      assertThatThrownBy(() -> job.run(end))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("Daily close interrupted");
    } finally {
      db.execute("ALTER TABLE close_line DROP CONSTRAINT fail_daily");
    }
    assertThat(db.queryForObject("SELECT count(*) FROM close_day", Integer.class)).isEqualTo(11);
    var first = db.queryForList("SELECT * FROM close_day ORDER BY day");
    job.run(end);
    var result = db.queryForList("SELECT * FROM close_day ORDER BY day");
    assertThat(result).hasSize(29);
    assertThat(result.subList(0, 11)).isEqualTo(first);
    assertThat(db.queryForObject("SELECT sum(turnover) FROM close_day", Long.class)).isEqualTo(
      41000
    );
    assertThat(db.queryForObject("SELECT count(*) FROM close_line", Integer.class)).isEqualTo(261);
    assertThat(db.queryForList("SELECT * FROM close_problems")).isEmpty();
    assertThat(
      db.queryForObject("SELECT sum(greatest(balance,0)) FROM close_trial", Long.class)
    ).isEqualTo(12000);
    assertThat(db.queryForObject("SELECT sum(payable) FROM close_items", Long.class)).isEqualTo(
      3000
    );
    tx.executeWithoutResult(status -> {
      db.update("UPDATE close_line SET debit=debit+1 WHERE account='AR' AND day=?", end);
      assertThat(db.queryForList("SELECT reason FROM close_problems", String.class)).contains(
        "ACCOUNT",
        "TRIAL"
      );
      status.setRollbackOnly();
    });
    tx.executeWithoutResult(s -> {
      db.update("UPDATE journal SET amount=amount+1 WHERE kind='PAY' AND sku='CLOSE-LAB'");
      assertThat(snapshot.capture(end, "retry")).isFalse();
      assertThat(report.problems(end)).anyMatch(row -> "SOURCE".equals(row.get("reason")));
      s.setRollbackOnly();
    });
    var csv = report.csv(end);
    assertThat(new String(csv, java.nio.charset.StandardCharsets.UTF_8).lines().toList())
      .hasSize(39)
      .contains("日次,2024-02-10,,0,,0,0,", "月次,2024-02-29,AP,,0,7000,10000,-3000");
    assertThat(report.values(end)).containsKeys("days", "openItems", "trial", "stock", "problems");
    job.run(end);
    assertThat(report.csv(end)).isEqualTo(csv);
    tx.executeWithoutResult(s -> {
      db.update(
        "UPDATE journal SET business_date=DATE '2024-03-01' WHERE kind='PAY' AND document='GR-LAB2'"
      );
      db.update(
        "UPDATE settlement SET business_date=DATE '2024-03-01' WHERE action='PAY' AND document='GR-LAB2'"
      );
      assertThat(report.csv(end)).isEqualTo(csv);
      assertThat(report.problems(end)).isNotEmpty();
      s.setRollbackOnly();
    });
    assertThat(db.queryForList("SELECT * FROM close_day ORDER BY day")).isEqualTo(result);
  }
}
