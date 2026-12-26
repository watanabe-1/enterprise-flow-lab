package lab.flow.planning;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import lab.flow.catalog.TestIdentity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "CATALOG_WRITE_TESTS", matches = "true")
class PlanningTest {

  @Autowired
  JdbcTemplate db;

  @Autowired
  JsonMapper json;

  @Autowired
  TransactionTemplate tx;

  @LocalServerPort
  int port;

  final Map<String, String> auth = new HashMap<>();

  JsonNode get(String role, String query, int status) throws Exception {
    try (var client = HttpClient.newHttpClient()) {
      var req = HttpRequest.newBuilder(
        URI.create("http://localhost:" + port + "/api/planning?" + query)
      );
      if (!role.isEmpty()) req.header(
        "Authorization",
        auth.computeIfAbsent(role, TestIdentity::bearer)
      );
      var result = client.send(req.build(), HttpResponse.BodyHandlers.ofString());
      assertThat(result.statusCode())
        .as(role + " " + query)
        .isEqualTo(status);
      return status == 200 ? json.readTree(result.body()) : null;
    }
  }

  @Test
  void accessAndDates() throws Exception {
    get("", "", 401);
    get("warehouse", "", 403);
    get("sales", "", 403);
    for (String q : List.of(
      "lead=0",
      "safety=-1",
      "review=91",
      "lead=1.5",
      "asOf=2024-02-30",
      "asOf=" + LocalDate.now(ZoneId.of("Asia/Tokyo"))
    ))
      get("admin", q, 400);
    assertThat(get("admin", "", 200).path("rows").isEmpty()).isTrue();
  }

  @Test
  void thresholdAndFutureIsolation() throws Exception {
    var q = "asOf=2024-04-28";
    tx.executeWithoutResult(s ->
      new ResourceDatabasePopulator(new ClassPathResource("planning.sql")).execute(
        db.getDataSource()
      )
    );
    try {
      var first = get("purchasing", q, 200).path("rows").get(0);
      assertThat(first.has("gross")).isFalse();
      var p = first.path("plan");
      assertThat(p.path("turns").asString()).isEqualTo("1.40");
      assertThat(p.path("status").asString()).isEqualTo("ORDER");
      assertThat(p.path("position").asInt()).isEqualTo(20);
      assertThat(p.path("forecast")).isEqualTo(
        json.readTree(
          """
          {"daily":"2.00","buffer":6,"point":20,"target":34,"proposal":14,"predicted":14}
          """
        )
      );
      assertThat(get("admin", q, 200).path("rows").get(0)).isEqualTo(first);
      assertThat(
        get("admin", q + "&lead=6", 200)
          .at("/rows/0/plan/status")
          .asString()
      ).isEqualTo("KEEP");
      assertThat(
        get("purchasing", "asOf=2024-04-02", 200).at("/rows/0/plan/status").asString()
      ).isEqualTo("SHORT_HISTORY");
      assertThat(
        get("admin", "asOf=2024-05-28", 200).at("/rows/0/plan/status").asString()
      ).isEqualTo("NO_SHIPMENTS");
      assertThat(get("admin", "review=90", 200).path("rows").get(0).has("evaluation")).isFalse();
      assertThat(get("accounting", q, 200).path("rows").get(0).has("plan")).isFalse();
      assertThat(first.at("/evaluation/actual").asInt()).isZero();
      tx.executeWithoutResult(s -> {
        db.update(
          """
          INSERT INTO logistics_doc(number,kind,source,partner_id,actor,warehouse,bin,sku,quantity,state) VALUES
          ('PLAN-S2','SALE',NULL,'HOKA','sales','E01','A-01','PLAN-LAB',10,'SHIPPED'),
          ('PLAN-G2','SHIPMENT','PLAN-S2','HOKA','warehouse','E01','A-01','PLAN-LAB',10,'SHIPPED')
          """
        );
        db.update(
          """
          INSERT INTO logistics_event(actor,action,request_key,payload,number,current_state,business_date,occurred_at,
          warehouse,bin,sku,serial,waiting,isolated,available,reserved)
          SELECT 'warehouse',action,gen_random_uuid(),'{}',doc,state,'2024-04-29','2024-04-29 00:00+09',
          'E01','A-01','PLAN-LAB','',0,0,available,reserved FROM (VALUES
          ('RESERVE','PLAN-S2','RESERVED',-10,10),('SHIP','PLAN-G2','SHIPPED',0,-10)) x(action,doc,state,available,reserved)
          """
        );
        db.update("UPDATE inventory_balance SET available=2 WHERE sku='PLAN-LAB'");
        db.update("UPDATE product SET retired=true WHERE sku='PLAN-LAB'");
        db.update(
          "INSERT INTO product_audit(sku,actor,operation,before_data,after_data,occurred_at) VALUES('PLAN-LAB','admin','RETIRE','{}','{}','2024-04-30 08:00+09')"
        );
      });
      var after = get("purchasing", q, 200).path("rows").get(0);
      assertThat(after.path("plan")).isEqualTo(p);
      assertThat(after.at("/evaluation/actual").asInt()).isEqualTo(10);
      assertThat(after.at("/evaluation/difference").asInt()).isEqualTo(-4);
      assertThat(
        get("admin", "asOf=2024-04-30", 200).at("/rows/0/plan/status").asString()
      ).isEqualTo("RETIRED");
    } finally {
      tx.executeWithoutResult(s -> {
        db.update("DELETE FROM product_audit WHERE sku='PLAN-LAB'");
        db.update("DELETE FROM logistics_event WHERE sku='PLAN-LAB'");
        db.update("DELETE FROM inventory_balance WHERE sku='PLAN-LAB'");
        db.update("DELETE FROM logistics_doc WHERE sku='PLAN-LAB'");
        db.update("DELETE FROM product WHERE sku='PLAN-LAB'");
      });
    }
  }
}
