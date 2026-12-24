package lab.flow;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.*;
import java.util.*;
import lab.flow.catalog.TestIdentity;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "CATALOG_WRITE_TESTS", matches = "true")
class LogisticsApiTest {

  @LocalServerPort
  int port;

  @Autowired
  JdbcTemplate db;

  @Autowired
  JsonMapper json;

  String id = "T" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

  String call(String role, String path, Object input, int expected) throws Exception {
    try (var client = HttpClient.newHttpClient()) {
      var req = HttpRequest.newBuilder(
        URI.create("http://localhost:" + port + "/api/" + path)
      ).timeout(java.time.Duration.ofSeconds(20));
      if (role != null) req.header("Authorization", TestIdentity.bearer(role));
      if (input != null) req
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(input)));
      var result = client.send(req.build(), HttpResponse.BodyHandlers.ofString());
      assertThat(result.statusCode()).as("%s %s", role, path).isEqualTo(expected);
      return result.body();
    }
  }

  @Test
  void independentRoles() throws Exception {
    var partner = new HashMap<String, Object>(
      Map.of(
        "id",
        id,
        "name",
        "検証法人",
        "role",
        "SUPPLIER",
        "start",
        "2020-01-01",
        "end",
        "2099-12-31",
        "stopped",
        false
      )
    );
    call(null, "partners", null, 401);
    call("sales", "partners", partner, 403);
    call("admin", "partners", partner, 200);
    try {
      partner.put("role", "CUSTOMER");
      call("admin", "partners", partner, 200);
      partner.put("role", "SUPPLIER");
      partner.put("stopped", true);
      call("admin", "partners", partner, 200);
      assertThat(call("purchasing", "partners?role=SUPPLIER", null, 200))
        .contains("葉月機材")
        .doesNotContain(id, "帆丘設計");
      assertThat(call("sales", "partners?role=CUSTOMER", null, 200))
        .contains(id, "帆丘設計")
        .doesNotContain("葉月機材");
      partner.put("stopped", false);
      partner.put("end", "2021-01-01");
      call("admin", "partners", partner, 200);
      assertThat(call("purchasing", "partners?role=SUPPLIER", null, 200)).doesNotContain(id);
      partner.put("start", "2100-01-01");
      call("admin", "partners", partner, 400);
    } finally {
      db.update("DELETE FROM partner_role WHERE partner_id=?", id);
      db.update("DELETE FROM partner WHERE id=?", id);
    }
  }

  @Test
  void binsAreUniqueWithinWarehouse() throws Exception {
    var east = Map.of("warehouse", "E01", "bin", id);
    var west = Map.of("warehouse", "W01", "bin", id);
    call("warehouse", "shelves", east, 403);
    call("admin", "shelves", east, 200);
    try {
      call("admin", "shelves", east, 409);
      call("admin", "shelves", west, 200);
      call("admin", "shelves", Map.of("warehouse", "UNKNOWN", "bin", id), 409);
      assertThat(call("warehouse", "shelves", null, 200)).contains("A-01", "B-01", id);
    } finally {
      db.update("DELETE FROM shelf WHERE bin=?", id);
    }
  }
}
