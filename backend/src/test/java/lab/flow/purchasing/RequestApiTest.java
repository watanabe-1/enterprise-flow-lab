package lab.flow.purchasing;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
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
class RequestApiTest {

  @Test
  void retiredGoodsBlockNewOperationsButKeepOriginalRecords() throws Exception {
    var input = body(key, 2);
    String no = number(send("purchasing", "", input));
    db.update("UPDATE product SET retired=true,version=version+1 WHERE sku=?", sku);
    assertThat(
      send("purchasing", "", body(UUID.randomUUID().toString(), 2)).statusCode()
    ).isEqualTo(409);
    assertThat(send("approver", "/" + no + "/approve", "").statusCode()).isEqualTo(409);
    assertThat(number(send("purchasing", "", input))).isEqualTo(no);
    assertThat(send("purchasing", "", null).body()).contains(sku, "PENDING");
    assertThat(send("purchasing", "/" + no + "/history", null).body()).contains(sku, "PENDING");
    assertThat(send("west", "/" + no + "/history", null).statusCode()).isEqualTo(404);
    assertThat(events()).containsExactly("PENDING");
  }

  @Test
  void formerApproverRemainsInHistoryAfterTransfer() throws Exception {
    String no = number(send("purchasing", "", body(key, 2)));
    String path = "/" + no + "/history";
    assertThat(send("approver", "/" + no + "/approve", "").statusCode()).isEqualTo(200);
    db.update("UPDATE product SET retired=true WHERE sku=?", sku);
    String actor = "service-account-verify-approver";
    try {
      db.update("UPDATE purchasing_member SET organization='WEST' WHERE login=?", actor);
      assertThat(send("approver", path, null).statusCode()).isEqualTo(404);
      var history = json.readTree(send("purchasing", path, null).body());
      assertThat(history.size()).isEqualTo(2);
      var event = history.get(1);
      assertThat(event.get("organization").asString()).isEqualTo("EAST");
      assertThat(event.get("actor").asString()).isEqualTo(actor);
      assertThat(event.get("previousState").asString()).isEqualTo("PENDING");
      assertThat(event.get("currentState").asString()).isEqualTo("APPROVED");
      assertThat(event.get("occurredAt").asString()).isNotBlank();
    } finally {
      db.update("UPDATE purchasing_member SET organization='EAST' WHERE login=?", actor);
    }
  }

  @Test
  void databaseFailureRollsBackBothTransitions() throws Exception {
    // Only the generated fixture can violate this temporary database constraint.
    var rule = "reject_" + key.replace("-", "");
    String add =
      "ALTER TABLE purchase_event ADD CONSTRAINT " +
      rule +
      " CHECK (sku <> '" +
      sku +
      "') NOT VALID";
    String drop = "ALTER TABLE purchase_event DROP CONSTRAINT " + rule;
    db.execute(add);
    try {
      var failed = send("purchasing", "", body(key, 2));
      assertThat(failed.statusCode()).isEqualTo(500);
      assertThat(failed.body()).contains("storage_failure").doesNotContain(key, sku, rule, "SQL");
      assertThat(events()).isEmpty();
      assertThat(
        db.queryForObject("SELECT count(*) FROM purchase_request WHERE sku=?", Integer.class, sku)
      ).isZero();
    } finally {
      db.execute(drop);
    }
    String no = number(send("purchasing", "", body(key, 2)));
    db.execute(add);
    try {
      assertThat(send("approver", "/" + no + "/approve", "").statusCode()).isEqualTo(500);
      assertThat(events()).containsExactly("PENDING");
      assertThat(
        db.queryForObject("SELECT state FROM purchase_request WHERE number=?", String.class, no)
      ).isEqualTo("PENDING");
    } finally {
      db.execute(drop);
    }
  }

  @Test
  void permissionsAndApprovalRace() throws Exception {
    var initial = send("purchasing", "", body(key, 2));
    String no = number(initial);
    String path = "/" + no + "/approve";
    assertThat(send("warehouse", "", null).statusCode()).isEqualTo(403);
    assertThat(send("purchasing", path, "").statusCode()).isEqualTo(403);
    assertThat(send("west", path, "").statusCode()).isEqualTo(403);
    assertThat(send("west", "", null).body()).doesNotContain(sku);
    assertThat(send("admin", path, "").statusCode()).isEqualTo(403);
    assertThat(send("approver", "", null).body()).contains(sku);
    assertThat(events()).containsExactly("PENDING");
    Callable<HttpResponse<String>> approve = () -> send("approver", path, "");
    var responses = pair(approve, approve);
    assertThat(responses).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(200, 409);
    assertThat(approve.call().statusCode()).isEqualTo(409);
    assertThat(events()).containsExactly("PENDING", "APPROVED");
    assertThat(send("purchasing", "", body(key, 2)).body()).contains(no, "APPROVED");
    assertThat(events()).hasSize(2);
  }

  @Test
  void cannotApproveOwnOrReadAnotherApplicantsReplay() throws Exception {
    String mine = number(send("approver", "", body(key, 8)));
    assertThat(send("approver", "/" + mine + "/approve", "").statusCode()).isEqualTo(403);
    assertThat(send("purchasing", "", null).body()).doesNotContain(sku);
    var unrelated = send("purchasing", "", body(key, 1));
    assertThat(unrelated.statusCode()).isEqualTo(201);
    assertThat(number(unrelated)).isNotEqualTo(mine);
    assertThat(json.readTree(unrelated.body()).get("quantity").asInt()).isEqualTo(1);
    assertThat(events()).containsExactly("PENDING", "PENDING");
  }

  @LocalServerPort
  int port;

  @Autowired
  JdbcTemplate db;

  @Autowired
  JsonMapper json;

  final String sku =
    "REQ-" + UUID.randomUUID().toString().substring(0, 15).toUpperCase(Locale.ROOT);
  final String key = UUID.randomUUID().toString();

  @BeforeEach
  void fixture() {
    db.update("INSERT INTO product(sku,name,serialized) VALUES(?,?,false)", sku, "申請検証");
  }

  @AfterEach
  void cleanup() {
    db.update("DELETE FROM purchase_event WHERE sku=?", sku);
    db.update("DELETE FROM purchase_request WHERE sku=?", sku);
    db.update("DELETE FROM product WHERE sku=?", sku);
  }

  String body(String k, int quantity) {
    return json.writeValueAsString(Map.of("sku", sku, "quantity", quantity, "requestKey", k));
  }

  HttpResponse<String> send(String login, String path, String body) throws Exception {
    try (var client = HttpClient.newHttpClient()) {
      var builder = HttpRequest.newBuilder(
        URI.create("http://localhost:" + port + "/api/purchase-requests" + path)
      ).timeout(Duration.ofSeconds(20));
      if (login != null) builder.header("Authorization", TestIdentity.bearer(login));
      if (body != null) builder
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(body));
      return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
  }

  String number(HttpResponse<String> r) {
    return json.readTree(r.body()).get("number").asString();
  }

  List<HttpResponse<String>> pair(
    Callable<HttpResponse<String>> first,
    Callable<HttpResponse<String>> second
  ) throws Exception {
    var start = new CyclicBarrier(2);
    try (var pool = Executors.newFixedThreadPool(2)) {
      var a = pool.submit(() -> {
        start.await(10, TimeUnit.SECONDS);
        return first.call();
      });
      var b = pool.submit(() -> {
        start.await(10, TimeUnit.SECONDS);
        return second.call();
      });
      return List.of(a.get(40, TimeUnit.SECONDS), b.get(40, TimeUnit.SECONDS));
    }
  }

  List<String> events() {
    return db.queryForList(
      "SELECT current_state FROM purchase_event WHERE sku=? ORDER BY id",
      String.class,
      sku
    );
  }

  @Test
  void concurrentReplayReturnsOriginalNumber() throws Exception {
    var input = body(key, 2);
    Callable<HttpResponse<String>> submit = () -> send("purchasing", "", input);
    var results = pair(submit, submit);
    assertThat(results).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(200, 201);
    String original = number(results.getFirst());
    assertThat(original).matches("PO-[1-9][0-9]*");
    assertThat(number(results.getLast())).isEqualTo(original);
    var replay = submit.call();
    assertThat(replay.statusCode()).isEqualTo(200);
    assertThat(number(replay)).isEqualTo(original);
    assertThat(send("purchasing", "", body(key, 3)).statusCode()).isEqualTo(409);
    assertThat(
      db.queryForList("SELECT quantity FROM purchase_request WHERE sku=?", Integer.class, sku)
    ).containsExactly(2);
    assertThat(events()).containsExactly("PENDING");
  }

  @Test
  void identicalGoodsWithDistinctKeysGetDistinctNumbers() throws Exception {
    var results = pair(
      () -> send("purchasing", "", body(key, 2)),
      () -> send("purchasing", "", body(UUID.randomUUID().toString(), 2))
    );
    assertThat(results).extracting(HttpResponse::statusCode).containsOnly(201);
    assertThat(number(results.getFirst())).isNotEqualTo(number(results.getLast()));
    assertThat(events()).hasSize(2);
  }

  @Test
  void invalidOrUnauthorizedInputCannotSubmit() throws Exception {
    assertThat(send(null, "", body(key, 2)).statusCode()).isEqualTo(401);
    assertThat(send("admin", "", body(key, 2)).statusCode()).isEqualTo(403);
    for (String bad : List.of(
      body(key, 0),
      body(key, -1),
      body("bad", 1),
      body(key, 1).replace("}", ",\"actor\":\"admin\"}")
    )) {
      assertThat(send("purchasing", "", bad).statusCode()).isEqualTo(400);
    }
    assertThat(events()).isEmpty();
  }
}
