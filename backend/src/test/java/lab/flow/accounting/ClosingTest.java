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
  AnnualClosing annual;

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

  @Autowired
  Accounts accounts;

  @Test
  void unfinishedMaterialsStayInAssets() {
    tx.executeWithoutResult(status -> {
      status.setRollbackOnly();
      db.update("UPDATE journal SET debit='WIP',kind='SUPPLY' WHERE kind='ISSUE'");
      var reports = (Map<?, ?>) accounts.view(accountant()).get("reports");
      assertThat(reports.get("assets")).isEqualTo("12000");
    });
  }

  private org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken accountant() {
    var jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test")
      .header("alg", "test")
      .claim("preferred_username", "accounting")
      .subject("accounting")
      .build();
    return new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(
      jwt
    );
  }

  @Test
  void importedPaymentKeyCannotReplayAsDomestic() {
    var login = accountant();
    assertThatThrownBy(() ->
      tx.executeWithoutResult(status -> {
        db.update("INSERT INTO import_contract VALUES('PO-LAB',10,100)");
        db.update(
          "INSERT INTO import_payment SELECT document,id,100,6000 FROM settlement WHERE document='GR-LAB1'"
        );
        var key = db.queryForObject(
          "SELECT request_key FROM settlement WHERE document='GR-LAB1'",
          UUID.class
        );
        accounts.settle(new Accounts.Command(key, "PAY", "GR-LAB1", "6000", null), login);
        status.setRollbackOnly();
      })
    ).isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class, e ->
      assertThat(e.getStatusCode().value()).isEqualTo(409)
    );
  }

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

  @Test
  void annualCarryResumesAndMatchesClosedMonths() throws Exception {
    String books = TestIdentity.bearer("accounting");
    String path = "accounting/annual";
    String command = "{\"year\":2024}";
    String query = path + "?year=2024";
    call(TestIdentity.bearer("admin"), path, command, 403);
    call(books, path, command, 409);
    var yearEnd = LocalDate.of(2024, 12, 31);
    try {
      tx.executeWithoutResult(t -> {
        for (int month = 1; month <= 12; month++) snapshot.capture(
          java.time.YearMonth.of(2024, month).atEndOfMonth(),
          "accounting"
        );
        db.update(
          "INSERT INTO close_day(period_end,day,entries,turnover) SELECT period_end,day,sum(entries),sum(debit) FROM close_expected GROUP BY period_end,day"
        );
        db.update(
          "INSERT INTO close_line SELECT period_end,day,account,debit,credit FROM close_expected"
        );
        db.update(
          "UPDATE close_run SET approved_at=now(),approved_by='admin' WHERE period_end<=?",
          yearEnd
        );
        db.update("UPDATE accounting_period SET closed_through=?", yearEnd);
      });
      String bills = "accounting/bills?month=2024-02";
      var printed = call(books, bills, null, 200).body();
      assertThat(printed).contains(
        "\"closed\":true",
        "2024-04-01",
        "GI-LAB",
        "GR-LAB1",
        "GR-LAB2",
        "10000",
        "9000"
      );
      assertThat(call(books, bills, null, 200).body()).isEqualTo(printed);
      assertThat(db.queryForObject("SELECT count(*) FROM journal", Integer.class)).isEqualTo(7);
      var before = call(books, query, null, 200).body();
      assertThat(before).contains("\"complete\":false", "2024-01-01", "2024-12-01");
      db.update("ALTER TABLE annual_opening ADD CONSTRAINT stop_carry_test CHECK (code<>'GOODS')");
      try {
        call(books, path, command, 500);
      } finally {
        db.update("ALTER TABLE annual_opening DROP CONSTRAINT stop_carry_test");
      }
      assertThat(db.queryForObject("SELECT count(*) FROM annual_opening", Integer.class)).isEqualTo(
        3
      );
      call(books, path, command, 200);
      var after = call(books, query, null, 200).body();
      assertThat(after).contains("\"complete\":true");
      tx.executeWithoutResult(status -> {
        status.setRollbackOnly();
        var original = annual.report(2024);
        var month = report.values(end);
        var file = report.csv(end);
        db.update("INSERT INTO ledger_account VALUES('NEW_ASSET','追加資産')");
        db.update("UPDATE ledger_account SET name='預金改名' WHERE code='BANK'");
        assertThat(snapshot.capture(end, "retry")).isFalse();
        assertThat(report.values(end)).isEqualTo(month);
        assertThat(report.csv(end)).isEqualTo(file);
        assertThat(annual.report(2024)).isEqualTo(original);
        var next = LocalDate.of(2025, 1, 31);
        assertThat(snapshot.capture(next, "accounting")).isTrue();
        assertThat(
          db.queryForList(
            "SELECT name FROM close_account WHERE period_end=? AND code IN ('BANK','NEW_ASSET')",
            String.class,
            next
          )
        ).containsExactlyInAnyOrder("預金改名", "追加資産");
      });
      assertThat(
        db.queryForList("SELECT balance::bigint FROM annual_opening ORDER BY code", Long.class)
      ).containsExactly(-3000L, 0L, 2000L, 4000L, 0L, -3000L);
      db.update("DELETE FROM annual_opening WHERE period_end=?", yearEnd);
      call(books, path, command, 200);
      assertThat(call(books, query, null, 200).body()).isEqualTo(after);
      long id = db.queryForObject(
        "SELECT id FROM settlement WHERE business_date=?",
        Long.class,
        end
      );
      call(
        books,
        "accounting",
        "{\"key\":\"" + UUID.randomUUID() + "\",\"action\":\"REVERSE\",\"original\":" + id + "}",
        200
      );
      assertThat(call(books, query, null, 200).body()).isEqualTo(after);
      assertThat(call(books, bills, null, 200).body()).isEqualTo(printed);
    } finally {
      tx.executeWithoutResult(t -> {
        db.update(
          "UPDATE accounting_period SET closed_through='1970-01-01' WHERE closed_through=?",
          yearEnd
        );
        db.update("DELETE FROM annual_opening WHERE period_end=?", yearEnd);
        for (String table : List.of("close_line", "close_day", "close_input", "close_run"))
          db.update(
            "DELETE FROM " + table + " WHERE period_end BETWEEN '2024-01-31' AND ?",
            yearEnd
          );
      });
    }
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
