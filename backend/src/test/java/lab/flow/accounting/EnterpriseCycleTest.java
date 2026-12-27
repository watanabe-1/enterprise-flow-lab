package lab.flow.accounting;

import static org.assertj.core.api.Assertions.*;

import java.time.*;
import java.util.*;
import lab.flow.catalog.TestIdentity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "ENTERPRISE_CYCLE", matches = "true")
class EnterpriseCycleTest {

  private static final ZoneId JST = ZoneId.of("Asia/Tokyo");

  @TestConfiguration
  static class ClosingDate {

    @Bean
    Clock clock() {
      // Only the eligibility check for month-end sees the following January.
      return Clock.fixed(
        LocalDate.now(JST).plusYears(1).withDayOfYear(1).atStartOfDay(JST).toInstant(),
        JST
      );
    }
  }

  @Autowired
  JdbcTemplate db;

  @LocalServerPort
  int port;

  private final Map<String, String> tokens = new HashMap<>();

  private RestClient client(String role) {
    return RestClient.builder()
      .baseUrl("http://localhost:" + port + "/api")
      .defaultHeader("Authorization", tokens.computeIfAbsent(role, TestIdentity::bearer))
      .build();
  }

  private Map<?, ?> post(String role, String path, Map<String, ?> input) {
    return client(role)
      .post()
      .uri("/" + path)
      .body(input)
      .retrieve()
      .body(Map.class);
  }

  private String operation(String role, String path, String action, Object... fields) {
    var cmd = new LinkedHashMap<String, Object>();
    cmd.put("action", action);
    cmd.put("key", UUID.randomUUID().toString());
    for (int i = 0; i < fields.length; i += 2) cmd.put((String) fields[i], fields[i + 1]);
    var result = post(role, path, cmd);
    assertThat((Object) post(role, path, cmd)).isEqualTo(result);
    return (String) result.get("number");
  }

  private long scalar(String query) {
    return db.queryForObject(query, Long.class);
  }

  @Test
  void procurementThroughAnnualOpening() {
    assertThat(db.queryForObject("SELECT current_database()", String.class)).matches(
      "cycle_run_[a-f0-9]{16}"
    );
    assertThat(scalar("SELECT count(*) FROM journal")).isZero();
    var month = YearMonth.now(JST);
    db.update(
      "INSERT INTO product(sku,name,serialized) VALUES('CYCLE-P','材料',false),('CYCLE-K','製品',false)"
    );
    db.update(
      "INSERT INTO monthly_budget(period_start,actor,request_key,sales,cost,depr,gain,loss) VALUES(?,'accounting',gen_random_uuid(),2800,800,800,0,0)",
      month.atDay(1)
    );
    var request = Map.of(
      "sku",
      "CYCLE-P",
      "quantity",
      6,
      "requestKey",
      UUID.randomUUID().toString()
    );
    String po = (String) post("purchasing", "purchase-requests", request).get("number");
    assertThat(post("purchasing", "purchase-requests", request).get("number")).isEqualTo(po);
    post("approver", "purchase-requests/" + po + "/approve", Map.of());
    String order = operation(
      "purchasing",
      "logistics",
      "ORDER",
      "ref",
      po,
      "warehouse",
      "E01",
      "bin",
      "A-01",
      "partner",
      "HAZUKI",
      "unitPrice",
      300
    );
    String receipt = operation("warehouse", "logistics", "RECEIVE", "ref", order, "quantity", 6);
    for (String action : List.of("ACCEPT", "STORE"))
      operation("warehouse", "logistics", action, "ref", receipt);
    operation(
      "admin",
      "production",
      "BOM",
      "product",
      "CYCLE-K",
      "component",
      "CYCLE-P",
      "per",
      "2",
      "standard",
      "800"
    );
    String plan = operation(
      "admin",
      "production",
      "PLAN",
      "product",
      "CYCLE-K",
      "quantity",
      "3",
      "partner",
      "HAZUKI",
      "warehouse",
      "E01",
      "bin",
      "A-01"
    );
    for (String action : List.of("START", "SUPPLY"))
      operation("warehouse", "production", action, "number", plan);
    String inspection = operation(
      "warehouse",
      "production",
      "INSPECT",
      "number",
      plan,
      "quantity",
      "2",
      "fee",
      "400"
    );
    String asset = operation(
      "warehouse",
      "assets",
      "ACQUIRE",
      "sku",
      "CYCLE-K",
      "warehouse",
      "E01",
      "bin",
      "A-01"
    );
    operation("accounting", "assets", "START", "number", asset, "months", "1");
    String sale = operation(
      "sales",
      "logistics",
      "SALE",
      "sku",
      "CYCLE-K",
      "warehouse",
      "E01",
      "bin",
      "A-01",
      "partner",
      "HOKA",
      "quantity",
      1,
      "unitPrice",
      3000
    );
    operation("sales", "logistics", "RESERVE", "ref", sale);
    for (String action : List.of("PICK", "PACK"))
      operation("warehouse", "logistics", action, "ref", sale);
    String shipment = operation("warehouse", "logistics", "SHIP", "ref", sale);
    operation("accounting", "accounting", "COLLECT", "document", shipment, "amount", "2400");
    operation("accounting", "accounting", "PAY", "document", receipt, "amount", "1800");
    operation("accounting", "accounting", "PAY", "document", inspection, "amount", "400");
    assertThat(scalar("SELECT count(*) FROM settlement")).isEqualTo(3);
    assertThat(scalar("SELECT count(*) FROM shipment_outbox")).isOne();
    assertThat(scalar("SELECT count(*) FROM purchase_event")).isEqualTo(2);
    assertThat(scalar("SELECT count(*) FROM logistics_event WHERE action='SUPPLY'")).isOne();
    assertThat(scalar("SELECT sum(remaining) FROM subcontract_balance")).isEqualTo(600);
    assertThat(scalar("SELECT sum(outstanding) FROM open_items WHERE account='AP'")).isZero();
    assertThat(scalar("SELECT sum(outstanding) FROM open_items WHERE account='AR'")).isEqualTo(600);
    assertThat(
      scalar("SELECT sum(waiting+available+isolated+reserved) FROM inventory_balance")
    ).isZero();
    assertThat(scalar("SELECT sum(quantity) FROM stock_value")).isZero();
    var run = Map.of("month", month.toString(), "action", "RUN");
    db.execute(
      "ALTER TABLE close_line ADD CONSTRAINT cycle_interrupt CHECK(extract(day FROM day)<>2)"
    );
    try {
      assertThatThrownBy(() -> post("accounting", "closing", run)).isInstanceOf(
        HttpServerErrorException.class
      );
      assertThat(scalar("SELECT count(*) FROM close_day")).isOne();
    } finally {
      db.execute("ALTER TABLE close_line DROP CONSTRAINT cycle_interrupt");
    }
    for (var m = month; m.getYear() == month.getYear(); m = m.plusMonths(1)) {
      var resume = Map.of("month", m.toString(), "action", "RUN");
      assertThat(post("accounting", "closing", resume).get("state")).isEqualTo("REVIEW");
      assertThat(
        post("admin", "closing", Map.of("month", m.toString(), "action", "CLOSE")).get("state")
      ).isEqualTo("CLOSED");
    }
    var carry = Map.of("year", month.getYear());
    assertThat(post("accounting", "accounting/annual", carry).get("complete")).isEqualTo(true);
    var opening = db.queryForList("SELECT * FROM annual_opening ORDER BY code");
    post("accounting", "accounting/annual", carry);
    assertThat(db.queryForList("SELECT * FROM annual_opening ORDER BY code")).isEqualTo(opening);
    assertThat(
      db.queryForList("SELECT balance::bigint FROM annual_opening ORDER BY code", Long.class)
    ).containsExactly(0L, 600L, 200L, 0L, 0L, 0L, -1400L, 600L);
    assertThat(scalar("SELECT count(*) FROM close_problems")).isZero();
    assertThat(scalar("SELECT count(*) FROM close_attempt WHERE outcome='FAILED'")).isOne();
    assertThat(
      scalar("SELECT count(*) FROM close_run WHERE approved_by=started_by OR approved_at IS NULL")
    ).isZero();
    assertThat(scalar("SELECT count(*) FROM journal WHERE kind='DEPRECIATION'")).isOne();
    String yearEnd = month.getYear() + "-12";
    operation(
      "accounting",
      "consolidation",
      "SUBMIT",
      "month",
      yearEnd,
      "document",
      shipment,
      "revision",
      "0",
      "purchase",
      "3000",
      "paid",
      "2400",
      "resale",
      "4000"
    );
    assertThat(scalar("SELECT consolidated FROM consolidated_trial WHERE code='SALES'")).isEqualTo(
      -4000
    );
    assertThat(scalar("SELECT sum(consolidated) FROM consolidated_trial")).isZero();
    assertThat(
      scalar(
        "SELECT sum(a.amount)-b.amount FROM monthly_actual_line a JOIN monthly_budget_line b USING(period_start,code) WHERE a.code='SALES' GROUP BY b.amount"
      )
    ).isEqualTo(200);
    System.out.println(
      "Cycle verified: one shipment, three payments, WIP 600, AR 600, bank 200, retained -1400, consolidated sales 4000"
    );
  }
}
