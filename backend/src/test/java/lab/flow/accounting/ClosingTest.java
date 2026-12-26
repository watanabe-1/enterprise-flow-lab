package lab.flow.accounting;

import static org.assertj.core.api.Assertions.*;

import java.net.URI;
import java.net.http.*;
import java.time.LocalDate;
import java.util.*;
import lab.flow.catalog.TestIdentity;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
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

  @LocalServerPort
  int port;

  final HttpClient client = HttpClient.newHttpClient();

  HttpResponse<String> call(String token, String path, String body, int status) throws Exception {
    var request = HttpRequest.newBuilder(
      URI.create("http://localhost:" + port + "/api/" + path)
    ).header("Authorization", token);
    if (body != null) request
      .header("Content-Type", "application/json")
      .POST(HttpRequest.BodyPublishers.ofString(body));
    var result = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    assertThat(result.statusCode())
      .as(path + " " + body + " " + result.body())
      .isEqualTo(status);
    return result;
  }

  @Autowired
  Ledger ledger;

  @Test
  void splitRefundCarriesForward() throws Exception {
    tx.executeWithoutResult(t -> {
      db.update("UPDATE settlement SET amount=8000 WHERE action='COLLECT'");
      db.update("UPDATE journal SET amount=8000 WHERE kind='COLLECT'");
      db.update(
        """
        INSERT INTO logistics_doc(number,kind,source,partner_id,actor,warehouse,bin,sku,quantity,state)
        VALUES('RT-LAB','RETURN','GI-LAB','HOKA','warehouse','E01','A-01','CLOSE-LAB',1,'QUARANTINED')
        """
      );
      long id = db.queryForObject(
        """
        INSERT INTO logistics_event(actor,action,request_key,payload,number,source,current_state,business_date,occurred_at,
         warehouse,bin,sku,serial,waiting,isolated,available,reserved)
        VALUES('warehouse','RETURN',gen_random_uuid(),'{}','RT-LAB','GI-LAB','QUARANTINED','2024-02-28','2024-02-28 09:00+09',
        'E01','A-01','CLOSE-LAB','',0,1,0,0) RETURNING id
        """,
        Long.class
      );
      db.update("UPDATE inventory_balance SET isolated=1 WHERE sku='CLOSE-LAB'");
      ledger.logistics(
        id,
        "RETURN",
        "RT-LAB",
        "CLOSE-LAB",
        "",
        "HOKA",
        1,
        null,
        end.minusDays(1),
        "warehouse"
      );
    });
    var books = TestIdentity.bearer("accounting");
    var admin = TestIdentity.bearer("admin");
    for (String month : List.of("2024-02", "2024-03")) {
      var cmd = "{\"action\":\"RUN\",\"month\":\"" + month + "\"}";
      call(books, "closing", cmd, 200);
      call(admin, "closing", cmd.replace("RUN", "CLOSE"), 200);
    }
    assertThat(
      db.queryForList(
        "SELECT refund FROM close_items WHERE document='GI-LAB' ORDER BY period_end",
        Integer.class
      )
    ).containsExactly(500, 500);
  }

  @Test
  void missingSaleAndSimultaneousRun() throws Exception {
    db.update("DELETE FROM journal WHERE sku='CLOSE-LAB' AND kind='SALE'");
    var books = TestIdentity.bearer("accounting");
    var admin = TestIdentity.bearer("admin");
    var cmd = "{\"action\":\"RUN\",\"month\":\"2024-02\"}";
    var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/closing"))
      .header("Authorization", books)
      .header("Content-Type", "application/json")
      .POST(HttpRequest.BodyPublishers.ofString(cmd))
      .build();
    var a = client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
    var b = client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
    assertThat(List.of(a.join().statusCode(), b.join().statusCode()))
      .contains(200)
      .containsOnly(200, 409);
    assertThat(db.queryForObject("SELECT count(*) FROM close_attempt", Integer.class)).isOne();
    assertThat(call(admin, "closing", null, 200).body()).contains("MISSING");
    call(admin, "closing", cmd.replace("RUN", "CLOSE"), 409);
  }

  @Test
  void monthly() throws Exception {
    var books = TestIdentity.bearer("accounting");
    var admin = TestIdentity.bearer("admin");
    var run = "{\"action\":\"RUN\",\"month\":\"2024-02\"}";
    var close = run.replace("RUN", "CLOSE");
    var csv = "closing/2024-02/csv";
    call(TestIdentity.bearer("warehouse"), "closing", null, 403);
    call(admin, "closing", run, 403);
    call(books, "closing", close, 403);
    call(books, "closing", run.replace("02", "13"), 400);
    call(books, "closing", run.replace("-02", "-03"), 409);
    call(books, "closing", run.replace("2024", "2999"), 409);
    call(admin, "closing", close, 409);
    call(books, csv, null, 409);
    {
      tx.executeWithoutResult(t -> {
        db.queryForObject("SELECT pg_advisory_xact_lock(4210404)", Object.class);
        try {
          call(books, "closing", run, 409);
        } catch (Exception e) {
          throw new IllegalStateException(e);
        }
      });
    }
    db.execute(
      "ALTER TABLE close_line ADD CONSTRAINT fail_http CHECK(day<>DATE '2024-02-12') NOT VALID"
    );
    try {
      call(books, "closing", run, 500);
    } finally {
      db.execute("ALTER TABLE close_line DROP CONSTRAINT fail_http");
    }
    assertThat(call(books, "closing", null, 200).body()).contains("FAILED");
    call(books, "closing", run, 200);
    call(books, "closing", run, 200);
    assertThat(
      db.queryForList("SELECT outcome FROM close_attempt ORDER BY id", String.class)
    ).containsExactly("FAILED", "REVIEW");
    db.update("UPDATE trade_price SET unit_price=1501 WHERE number='SO-LAB'");
    assertThat(call(admin, "closing", null, 200).body()).contains("PRICE");
    call(admin, "closing", close, 409);
    db.update("UPDATE trade_price SET unit_price=1500 WHERE number='SO-LAB'");
    db.update("UPDATE close_line SET debit=1 WHERE account='AR' AND day=?", end);
    call(admin, "closing", close, 409);
    db.update("UPDATE close_line SET debit=0 WHERE account='AR' AND day=?", end);
    var actor = call(admin, "closing", null, 200).body().split("\"login\":\"")[1].split("\"")[0];
    db.update("UPDATE close_run SET started_by=?", actor);
    call(admin, "closing", close, 409);
    db.update("UPDATE close_run SET started_by=(SELECT actor FROM close_attempt LIMIT 1)");
    assertThat(
      db.queryForObject("SELECT closed_through FROM accounting_period", LocalDate.class)
    ).isEqualTo("1970-01-01");
    call(admin, "closing", close, 200);
    var stamp = db.queryForList("SELECT * FROM close_run");
    call(admin, "closing", close, 200);
    call(books, "closing", run, 200);
    assertThat(db.queryForList("SELECT * FROM close_run")).isEqualTo(stamp);
    assertThatThrownBy(() ->
      db.update("UPDATE journal SET amount=amount+1 WHERE business_date=?", end)
    ).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    assertThatThrownBy(() ->
      db.update("DELETE FROM settlement WHERE business_date=?", end)
    ).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    var file = call(books, csv, null, 200).body();
    call(books, "closing", run.replace("-02", "-03"), 200);
    assertThat(
      db.queryForObject(
        "SELECT sum(entries) FROM close_day WHERE period_end='2024-03-31'",
        Integer.class
      )
    ).isZero();
    assertThat(
      db.queryForObject(
        "SELECT sum(payable) FROM close_items WHERE period_end='2024-03-31'",
        Integer.class
      )
    ).isEqualTo(3000);
    call(admin, "closing", close.replace("-02", "-03"), 200);
    long id = db.queryForObject("SELECT id FROM settlement WHERE business_date=?", Long.class, end);
    call(
      books,
      "accounting",
      "{\"key\":\"" + UUID.randomUUID() + "\",\"action\":\"REVERSE\",\"original\":" + id + "}",
      200
    );
    assertThat(
      db.queryForObject(
        "SELECT business_date FROM settlement WHERE original=?",
        LocalDate.class,
        id
      )
    ).isEqualTo(LocalDate.now(java.time.ZoneId.of("Asia/Tokyo")));
    assertThat(call(admin, csv, null, 200).body()).isEqualTo(file);
  }

  @BeforeEach
  void setup() {
    tx.executeWithoutResult(s -> {
      assertThat(db.queryForObject("SELECT count(*) FROM journal", Integer.class)).isZero();
      assertThat(db.queryForObject("SELECT count(*) FROM close_run", Integer.class)).isZero();
      assertThat(
        db.queryForObject("SELECT closed_through FROM accounting_period", LocalDate.class)
      ).isEqualTo("1970-01-01");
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
      db.update(
        "UPDATE accounting_period SET closed_through='1970-01-01' WHERE closed_through IN ('2024-02-29','2024-03-31')"
      );
      for (String table : List.of(
        "close_attempt",
        "close_line",
        "close_day",
        "close_input",
        "close_run"
      ))
        db.update("DELETE FROM " + table + " WHERE period_end IN (?,DATE '2024-03-31')", end);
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
