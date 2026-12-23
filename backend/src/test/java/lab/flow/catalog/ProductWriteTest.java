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
    try (var client = HttpClient.newHttpClient()) {
      var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/products"))
        .timeout(Duration.ofSeconds(15))
        .header("Content-Type", "application/json");
      if (role != null) request.header("Authorization", TestIdentity.bearer(role));
      if (body != null) request.POST(HttpRequest.BodyPublishers.ofString(body));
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
    }
  }

  @org.junit.jupiter.api.AfterEach
  void removeFixture() {
    jdbc.update("DELETE FROM product WHERE sku=?", sku);
  }
}
