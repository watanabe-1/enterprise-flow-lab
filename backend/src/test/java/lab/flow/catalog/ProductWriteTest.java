package lab.flow.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "CATALOG_WRITE_TESTS", matches = "true")
class ProductWriteTest {

  @LocalServerPort
  int port;

  @Autowired
  JdbcTemplate jdbc;

  private final String sku = UUID.randomUUID()
    .toString()
    .replace("-", "")
    .toUpperCase(java.util.Locale.ROOT);

  private HttpResponse<String> post(String body) throws Exception {
    return call("admin", body);
  }

  private HttpResponse<String> call(String role, String body) throws Exception {
    return send(role, body == null ? "GET" : "POST", "", body);
  }

  private HttpResponse<String> send(
    String role,
    String method,
    String suffix,
    String body
  ) throws Exception {
    try (var client = HttpClient.newHttpClient()) {
      var request = HttpRequest.newBuilder(
        URI.create("http://localhost:" + port + "/api/products" + suffix)
      )
        .timeout(Duration.ofSeconds(15))
        .header("Content-Type", "application/json");
      if (role != null) request.header("Authorization", TestIdentity.bearer(role));
      if (body != null) request.method(method, HttpRequest.BodyPublishers.ofString(body));
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
  }

  private String payload(String code) {
    return "{\"sku\":\"" + code + "\",\"name\":\"USBケーブル\",\"serialized\":false}";
  }

  @Test
  void roleMatrix() throws Exception {
    assertThat(call(null, null).statusCode()).isEqualTo(401);
    assertThat(call(null, payload(sku)).statusCode()).isEqualTo(401);
    for (String role : new String[] { "purchasing", "warehouse", "sales", "accounting", "admin" }) {
      assertThat(call(role, null).statusCode()).as(role).isEqualTo(200);
      if (!role.equals("admin")) assertThat(call(role, payload(sku)).statusCode())
        .as(role)
        .isEqualTo(403);
    }
    assertThat(
      jdbc.queryForObject("SELECT count(*) FROM product WHERE sku=?", Integer.class, sku)
    ).isZero();
    assertThat(post(payload(sku)).statusCode()).isEqualTo(201);
  }

  @Test
  void invalidRequestsLeaveNoRows() throws Exception {
    var count = jdbc.queryForObject("SELECT count(*) FROM product", Long.class);
    for (String code : new String[] { "", " ", "---", "A--B", "-A", "A-", "a", "Ａ", sku + "A" }) {
      var response = post(payload(code));
      assertThat(response.statusCode()).isEqualTo(400);
      assertThat(response.body()).contains("\"field\":\"sku\"", "invalid");
    }
    for (String body : new String[] {
      payload(sku).replace("USBケーブル", "   "),
      payload(sku).replace("USBケーブル", "A".repeat(101)),
      payload(sku).replace(",\"serialized\":false", ""),
      payload(sku).replace("false", "null"),
      payload(sku).replace("false", "\"false\""),
      payload(sku).replace("\"USBケーブル\"", "123"),
      payload(sku).replace("}", ",\"retired\":true}"),
      "{",
    })
      assertThat(post(body).statusCode()).isEqualTo(400);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM product", Long.class)).isEqualTo(count);
  }

  @Test
  void competingRegistrationsCommitExactlyOnce() throws Exception {
    var barrier = new CyclicBarrier(2);
    try (var pool = Executors.newFixedThreadPool(2)) {
      java.util.concurrent.Callable<HttpResponse<String>> register = () -> {
        barrier.await(10, TimeUnit.SECONDS);
        return post(payload(sku));
      };
      var first = pool.submit(register);
      var second = pool.submit(register);
      var responses = java.util.List.of(first.get(), second.get());
      assertThat(responses)
        .extracting(HttpResponse::statusCode)
        .containsExactlyInAnyOrder(201, 409);
      for (var response : responses) {
        if (response.statusCode() == 201) assertThat(response.body()).contains(
          sku,
          "USBケーブル",
          "\"serialized\":false"
        );
        else assertThat(response.body()).contains("duplicate", "sku");
      }
      assertThat(
        jdbc.queryForList("SELECT name FROM product WHERE sku=?", String.class, sku)
      ).containsExactly("USBケーブル");
      assertThat(history()).containsExactly("CREATE");
    }
  }

  @Autowired
  ProductService service;

  private static final String CHANGE = "{\"version\":0,\"name\":\"変更後\"}";
  private static final String RETIRE = "{\"version\":0}";

  private java.util.List<String> history() {
    return jdbc.queryForList(
      "SELECT operation FROM product_audit WHERE sku=? ORDER BY id",
      String.class,
      sku
    );
  }

  @Test
  void changesAndRetirementAreRestricted() throws Exception {
    assertThat(send("admin", "PATCH", "/" + sku, CHANGE).statusCode()).isEqualTo(404);
    assertThat(post(payload(sku)).statusCode()).isEqualTo(201);
    for (String role : new String[] { null, "purchasing", "warehouse", "sales", "accounting" }) {
      int expected = role == null ? 401 : 403;
      assertThat(send(role, "PATCH", "/" + sku, CHANGE).statusCode()).isEqualTo(expected);
      assertThat(send(role, "POST", "/" + sku + "/retire", RETIRE).statusCode()).isEqualTo(
        expected
      );
    }
    assertThat(
      send(
        "admin",
        "PATCH",
        "/" + sku,
        "{\"version\":0,\"name\":\"変更\",\"serialized\":true}"
      ).statusCode()
    ).isEqualTo(400);
    assertThat(history()).containsExactly("CREATE");
    assertThat(send("admin", "POST", "/" + sku + "/retire", RETIRE).statusCode()).isEqualTo(200);
    assertThat(call("warehouse", null).body()).doesNotContain(sku);
    assertThat(send("warehouse", "GET", "?includeRetired=true", null).body()).contains(sku);
    assertThat(post(payload(sku)).statusCode()).isEqualTo(409);
    assertThat(send("admin", "PATCH", "/" + sku, CHANGE).statusCode()).isEqualTo(409);
    assertThat(send("admin", "POST", "/" + sku + "/retire", RETIRE).statusCode()).isEqualTo(409);
    assertThat(history()).containsExactly("CREATE", "RETIRE");
    assertThat(
      jdbc.queryForObject(
        "SELECT count(*) FROM product_audit WHERE sku=? AND actor LIKE 'service-account-verify-admin (%)'",
        Integer.class,
        sku
      )
    ).isEqualTo(2);
    assertThat(
      jdbc.queryForObject("SELECT name FROM product WHERE retired AND sku=?", String.class, sku)
    ).isEqualTo("USBケーブル");
  }

  @Test
  void staleEditCannotOverwriteWinner() throws Exception {
    assertThat(post(payload(sku)).statusCode()).isEqualTo(201);
    var barrier = new CyclicBarrier(2);
    try (var pool = Executors.newFixedThreadPool(2)) {
      var a = pool.submit(() -> {
        barrier.await(10, TimeUnit.SECONDS);
        return send("admin", "PATCH", "/" + sku, CHANGE);
      });
      var b = pool.submit(() -> {
        barrier.await(10, TimeUnit.SECONDS);
        return send("admin", "PATCH", "/" + sku, CHANGE.replace("変更後", "別の名称"));
      });
      var x = a.get();
      var y = b.get();
      assertThat(java.util.List.of(x.statusCode(), y.statusCode())).containsExactlyInAnyOrder(
        200,
        409
      );
      String winner = x.statusCode() == 200 ? "変更後" : "別の名称";
      assertThat(
        jdbc.queryForObject("SELECT name FROM product WHERE version=1 AND sku=?", String.class, sku)
      ).isEqualTo(winner);
      assertThat(history()).containsExactly("CREATE", "RENAME");
      assertThat(
        jdbc.queryForObject(
          "SELECT after_data->>'name' FROM product_audit WHERE sku=? AND operation='RENAME' AND before_data->>'name'='USBケーブル' AND actor <> '' AND occurred_at IS NOT NULL",
          String.class,
          sku
        )
      ).isEqualTo(winner);
    }
  }

  @Test
  void auditConstraintFailureRollsBackProduct() throws Exception {
    org.assertj.core.api.Assertions.assertThatThrownBy(() ->
      service.create(new CreateProduct(sku, "商品", false), "")
    )
      .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
      .hasMessageContaining("product_audit_actor_check");
    assertThat(history()).isEmpty();
    assertThat(post(payload(sku)).statusCode()).isEqualTo(201);
    org.assertj.core.api.Assertions.assertThatThrownBy(() ->
      service.rename(sku, "変更後", 0, "")
    ).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    org.assertj.core.api.Assertions.assertThatThrownBy(() ->
      service.retire(sku, 0, "")
    ).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    assertThat(
      jdbc.queryForObject(
        "SELECT name FROM product WHERE version=0 AND NOT retired AND sku=?",
        String.class,
        sku
      )
    ).isEqualTo("USBケーブル");
    assertThat(history()).containsExactly("CREATE");
  }

  @org.junit.jupiter.api.AfterEach
  void removeFixture() {
    jdbc.update("DELETE FROM product_audit WHERE sku=?", sku);
    jdbc.update("DELETE FROM product WHERE sku=?", sku);
  }
}
