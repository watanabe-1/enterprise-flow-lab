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
    var result = exchange(role, path, input);
    assertThat(result.statusCode()).as("%s %s", role, path).isEqualTo(expected);
    return result.body();
  }

  HttpResponse<String> exchange(String role, String path, Object input) throws Exception {
    try (var client = HttpClient.newHttpClient()) {
      var req = HttpRequest.newBuilder(
        URI.create("http://localhost:" + port + "/api/" + path)
      ).timeout(java.time.Duration.ofSeconds(20));
      if (role != null) req.header("Authorization", TestIdentity.bearer(role));
      if (input != null) req
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(input)));
      return client.send(req.build(), HttpResponse.BodyHandlers.ofString());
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

  String post(String role, Map<String, Object> body, int status) throws Exception {
    String result = call(role, "logistics", body, status);
    return status == 200 ? json.readTree(result).get("number").asString() : "";
  }

  Map<String, Object> operation(String action, String ref, Object... args) {
    Map<String, Object> data = new HashMap<>();
    data.put("action", action);
    data.put("key", UUID.randomUUID().toString());
    if (ref != null) data.put("ref", ref);
    for (int i = 0; i < args.length; i += 2) data.put((String) args[i], args[i + 1]);
    return data;
  }

  String request(int count) throws Exception {
    var input = Map.of("requestKey", UUID.randomUUID().toString(), "sku", id, "quantity", count);
    return json
      .readTree(call("purchasing", "purchase-requests", input, 201))
      .get("number")
      .asString();
  }

  String order(int count) throws Exception {
    String no = request(count);
    var data = operation("ORDER", no, "partner", "HAZUKI", "warehouse", "E01", "bin", "A-01");
    post("purchasing", data, 409);
    call("approver", "purchase-requests/" + no + "/approve", Map.of(), 200);
    post("approver", data, 403);
    post(
      "purchasing",
      operation("ORDER", no, "partner", "HOKA", "warehouse", "E01", "bin", "A-01"),
      409
    );
    String number = post("purchasing", data, 200);
    assertThat(post("purchasing", data, 200)).isEqualTo(number);
    data.put("key", UUID.randomUUID().toString());
    post("purchasing", data, 409);
    return number;
  }

  void product(boolean serial) {
    db.update("INSERT INTO product(sku,name,serialized) VALUES(?,?,?)", id, "試験商品", serial);
  }

  @Test
  void scheduledReceipts() throws Exception {
    product(false);
    try {
      String po = order(10);
      assertThat(call("warehouse", "calendar?time=2026-01-01T00:00", null, 200)).contains(
        "2026-01-05"
      );
      var due = java.time.LocalDate.of(java.time.Year.now().getValue() + 1, 2, 1).with(
        java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.FRIDAY)
      );
      var input = Map.of(
        "key",
        UUID.randomUUID(),
        "revision",
        0,
        "document",
        po,
        "due",
        due.toString(),
        "reason",
        "分納の確認"
      );
      call("purchasing", "delivery-dates", input, 403);
      call("warehouse", "delivery-dates", input, 200);
      call(
        "warehouse",
        "delivery-dates",
        Map.of(
          "key",
          UUID.randomUUID(),
          "revision",
          0,
          "document",
          po,
          "due",
          due.toString(),
          "reason",
          "同時変更"
        ),
        409
      );
      var first = receive(po, 6);
      var last = receive(po, 4);
      for (var entry : Map.of(first, due, last, due.plusDays(3)).entrySet()) {
        var day = entry.getValue();
        db.update(
          "UPDATE logistics_event SET business_date=?,occurred_at=? WHERE number=? AND action='RECEIVE'",
          day,
          day.atStartOfDay(java.time.ZoneId.of("Asia/Tokyo")).toOffsetDateTime(),
          entry.getKey()
        );
      }
      call("warehouse", "delivery-dates", input, 200);
      var dates = json.readTree(call("purchasing", "logistics", null, 200)).get("schedules");
      assertThat(dates.toString()).contains(
        po,
        first,
        last,
        "\"remainingAtDue\":4",
        "\"remaining\":0"
      );
      assertThat(call("sales", "logistics", null, 200)).doesNotContain(po);
    } finally {
      cleanup();
    }
  }

  void cleanup() {
    db.update(
      "DELETE FROM delivery_date WHERE document IN (SELECT number FROM logistics_doc WHERE sku=?)",
      id
    );
    db.update("DELETE FROM journal WHERE sku=?", id);
    db.update(
      "DELETE FROM settlement WHERE document IN (SELECT number FROM logistics_doc WHERE sku=?)",
      id
    );
    db.update(
      "DELETE FROM trade_price WHERE number IN (SELECT number FROM logistics_doc WHERE sku=?)",
      id
    );
    db.update("DELETE FROM logistics_event WHERE sku=?", id);
    db.update("DELETE FROM stock_count WHERE sku=?", id);
    db.update("DELETE FROM logistics_doc WHERE sku=?", id);
    db.update("DELETE FROM inventory_balance WHERE sku=?", id);
    db.update("DELETE FROM purchase_event WHERE sku=?", id);
    db.update("DELETE FROM purchase_request WHERE sku=?", id);
    db.update("DELETE FROM product WHERE sku=?", id);
  }

  void balance(long waiting, long isolated, long available, long reserved) {
    String columns =
      "coalesce(sum(waiting),0),coalesce(sum(isolated),0),coalesce(sum(available),0),coalesce(sum(reserved),0)";
    for (String table : List.of("inventory_balance", "logistics_event")) {
      var row = db.queryForObject(
        "SELECT " + columns + " FROM " + table + " WHERE sku=? AND warehouse='E01' AND bin='A-01'",
        (rs, i) -> List.of(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4)),
        id
      );
      assertThat(row).containsExactly(waiting, isolated, available, reserved);
    }
  }

  String receive(String po, int n) throws Exception {
    var input = operation("RECEIVE", po, "quantity", n);
    var gr = post("warehouse", input, 200);
    assertThat(gr).startsWith("GR-");
    assertThat(post("warehouse", input, 200)).isEqualTo(gr);
    input.put("quantity", n + 1);
    post("warehouse", input, 409);
    return gr;
  }

  void store(String gr) throws Exception {
    post("warehouse", operation("ACCEPT", gr), 200);
    post("warehouse", operation("ACCEPT", gr), 409);
    post("warehouse", operation("STORE", gr), 200);
    post("warehouse", operation("STORE", gr), 409);
  }

  @Test
  void splitReceipts() throws Exception {
    product(false);
    try {
      String po = order(10);
      balance(0, 0, 0, 0);
      post("sales", operation("RECEIVE", po, "quantity", 6), 403);
      String first = receive(po, 6);
      balance(6, 0, 0, 0);
      post("warehouse", operation("RECEIVE", po, "quantity", 5), 409);
      store(first);
      balance(0, 0, 6, 0);
      String last = receive(po, 4);
      assertThat(last).isNotEqualTo(first);
      balance(4, 0, 6, 0);
      store(last);
      balance(0, 0, 10, 0);
      post("warehouse", operation("RECEIVE", po, "quantity", 1), 409);
    } finally {
      cleanup();
    }
  }

  @Test
  void sameSerialCannotEnterTwice() throws Exception {
    product(true);
    try {
      var po = order(2);
      post("warehouse", operation("RECEIVE", po, "quantity", 1), 400);
      var first = post("warehouse", operation("RECEIVE", po, "quantity", 1, "serial", "A-1"), 200);
      post("warehouse", operation("RECEIVE", po, "quantity", 1, "serial", "A-1"), 409);
      balance(1, 0, 0, 0);
      store(first);
      post("warehouse", operation("RECEIVE", po, "quantity", 1, "serial", "A-2"), 200);
      balance(1, 0, 1, 0);
    } finally {
      cleanup();
    }
  }

  @Test
  void ledgerFailureUndoesReceipt() throws Exception {
    product(false);
    try {
      var po = order(1);
      var input = operation("RECEIVE", po, "quantity", 1);
      String constraint = "fail_" + id;
      // Both identifiers and the test SKU use only generated ASCII letters and digits.
      db.execute(
        "ALTER TABLE logistics_event ADD CONSTRAINT " +
          constraint +
          " CHECK (action <> 'RECEIVE' OR sku <> '" +
          id +
          "')"
      );
      try {
        String error = call("warehouse", "logistics", input, 500);
        assertThat(error).doesNotContain(id, "INSERT", input.get("key").toString());
        balance(0, 0, 0, 0);
        assertThat(
          db.queryForObject("SELECT processed FROM logistics_doc WHERE number=?", Integer.class, po)
        ).isZero();
        assertThat(
          db.queryForObject("SELECT count(*) FROM logistics_doc WHERE sku=?", Integer.class, id)
        ).isOne();
      } finally {
        db.execute("ALTER TABLE logistics_event DROP CONSTRAINT " + constraint);
      }
      String gr = post("warehouse", input, 200);
      assertThat(gr).startsWith("GR-");
      balance(1, 0, 0, 0);
    } finally {
      cleanup();
    }
  }

  String sale(int qty, String serial, String wh, String bin) throws Exception {
    return post(
      "sales",
      operation(
        "SALE",
        null,
        "warehouse",
        wh,
        "bin",
        bin,
        "sku",
        id,
        "partner",
        "HOKA",
        "quantity",
        qty,
        "serial",
        serial
      ),
      200
    );
  }

  String sale(int qty) throws Exception {
    return sale(qty, "", "E01", "A-01");
  }

  String reserve(String no) throws Exception {
    return json
      .readTree(call("sales", "logistics", operation("RESERVE", no), 200))
      .get("state")
      .asString();
  }

  @Test
  void lastUnitAndCancellation() throws Exception {
    product(false);
    try {
      String gr = receive(order(1), 1);
      String a = sale(1),
        b = sale(1);
      String waiting = sale(1);
      assertThat(reserve(waiting)).isEqualTo("HOLD");
      post("sales", operation("RESERVE", waiting), 409);
      store(gr);
      assertThat(reserve(sale(1, "", "W01", "B-01"))).isEqualTo("HOLD");
      post("warehouse", operation("RESERVE", a), 403);
      var barrier = new java.util.concurrent.CyclicBarrier(2);
      try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
        var left = pool.submit(() -> {
          barrier.await();
          return reserve(a);
        });
        var right = pool.submit(() -> {
          barrier.await();
          return reserve(b);
        });
        String result = left.get();
        assertThat(List.of(result, right.get())).containsExactlyInAnyOrder("RESERVED", "HOLD");
        balance(0, 0, 0, 1);
        String winner = result.equals("RESERVED") ? a : b;
        var cancel = operation("CANCEL", winner);
        post("sales", cancel, 200);
        post("sales", cancel, 200);
        post("sales", operation("CANCEL", winner), 409);
        balance(0, 0, 1, 0);
      }
    } finally {
      cleanup();
    }
  }

  @Test
  void isolatedStockCannotBeReserved() throws Exception {
    product(false);
    try {
      var po = order(3);
      store(receive(po, 1));
      var bad = receive(po, 2);
      post("warehouse", operation("REJECT", bad), 200);
      assertThat(reserve(sale(2))).isEqualTo("HOLD");
      balance(0, 2, 1, 0);
    } finally {
      cleanup();
    }
  }

  String ship(String so) throws Exception {
    post("warehouse", operation("SHIP", so), 409);
    post("warehouse", operation("PICK", so), 200);
    post("warehouse", operation("PACK", so), 200);
    var command = operation("SHIP", so);
    String gi = post("warehouse", command, 200);
    assertThat(post("warehouse", command, 200)).isEqualTo(gi);
    assertThat(
      db.queryForObject(
        """
        SELECT count(*) FROM shipment_outbox o JOIN logistics_doc d ON d.number=o.shipment
        JOIN logistics_event e ON e.id=o.event_id
        WHERE o.shipment=? AND o.quantity=d.quantity AND o.published_at IS NULL
        AND (o.business_date,o.occurred_at,o.warehouse,o.sku)=(e.business_date,e.occurred_at,d.warehouse,d.sku)
        """,
        Integer.class,
        gi
      )
    ).isOne();
    post("warehouse", operation("SHIP", so), 409);
    post("sales", operation("CANCEL", so), 409);
    return gi;
  }

  Map<String, Object> refund(String gi, int qty, String serial) {
    return operation("RETURN", gi, "sku", id, "partner", "HOKA", "quantity", qty, "serial", serial);
  }

  @Test
  void bulkJourney() throws Exception {
    product(false);
    try {
      var po = order(10);
      store(receive(po, 6));
      store(receive(po, 4));
      String so = sale(9);
      assertThat(reserve(so)).isEqualTo("RESERVED");
      balance(0, 0, 1, 9);
      var gi = ship(so);
      balance(0, 0, 1, 0);
      String last = sale(1);
      reserve(last);
      ship(last);
      balance(0, 0, 0, 0);
      post("warehouse", refund(gi, 10, ""), 409);
      String rt = post("warehouse", refund(gi, 3, ""), 200);
      balance(0, 3, 0, 0);
      post("warehouse", operation("RELEASE", rt), 200);
      post("warehouse", operation("RELEASE", rt), 409);
      balance(0, 0, 3, 0);
    } finally {
      cleanup();
    }
  }

  @Test
  void traceUnitThroughReturn() throws Exception {
    product(true);
    try {
      String po = order(2);
      String gr = post("warehouse", operation("RECEIVE", po, "quantity", 1, "serial", "S-1"), 200);
      var so = sale(1, "S-1", "E01", "A-01");
      assertThat(reserve(so)).isEqualTo("HOLD");
      store(gr);
      String bad = post("warehouse", operation("RECEIVE", po, "quantity", 1, "serial", "S-2"), 200);
      post("warehouse", operation("REJECT", bad), 200);
      assertThat(reserve(sale(1, "S-2", "E01", "A-01"))).isEqualTo("HOLD");
      reserve(so);
      String gi = ship(so);
      post("warehouse", refund(gi, 1, "S-2"), 409);
      String rt = post("warehouse", refund(gi, 1, "S-1"), 200);
      post("warehouse", refund(gi, 1, "S-1"), 409);
      balance(0, 2, 0, 0);
      post("warehouse", operation("RELEASE", rt), 200);
      balance(0, 1, 1, 0);
    } finally {
      cleanup();
    }
  }

  void retire() {
    db.update("UPDATE product SET retired=true,version=version+1 WHERE sku=?", id);
  }

  @Test
  void clearRetiredStockWithApproval() throws Exception {
    product(false);
    try {
      store(receive(order(2), 2));
      retire();
      call(
        "purchasing",
        "purchase-requests",
        Map.of("requestKey", UUID.randomUUID().toString(), "sku", id, "quantity", 1),
        409
      );
      var cmd = operation(
        "ADJUST",
        null,
        "warehouse",
        "E01",
        "bin",
        "A-01",
        "sku",
        id,
        "quantity",
        -2,
        "reason",
        "廃止整理"
      );
      post("sales", cmd, 403);
      var no = post("warehouse", cmd, 200);
      balance(0, 0, 2, 0);
      var approve = operation("AUTHORIZE", no);
      post("warehouse", approve, 403);
      post("admin", approve, 200);
      post("admin", approve, 200);
      post("admin", operation("AUTHORIZE", no), 409);
      balance(0, 0, 0, 0);
    } finally {
      cleanup();
    }
  }

  @Test
  void finishConfirmedRemainder() throws Exception {
    product(false);
    try {
      var po = order(10);
      store(receive(po, 6));
      retire();
      store(receive(po, 4));
      post("warehouse", operation("RECEIVE", po, "quantity", 1), 409);
      post(
        "sales",
        operation(
          "SALE",
          null,
          "warehouse",
          "E01",
          "bin",
          "A-01",
          "sku",
          id,
          "partner",
          "HOKA",
          "quantity",
          1
        ),
        409
      );
      balance(0, 0, 10, 0);
    } finally {
      cleanup();
    }
  }

  @Test
  void retiredReturnNeedsOriginalShipment() throws Exception {
    product(false);
    try {
      store(receive(order(1), 1));
      String so = sale(1);
      reserve(so);
      String gi = ship(so);
      retire();
      var wrong = refund(gi, 1, "");
      wrong.put("sku", "AC-001");
      post("warehouse", wrong, 409);
      wrong = refund(gi, 1, "");
      wrong.put("partner", "HAZUKI");
      post("warehouse", wrong, 409);
      String rt = post("warehouse", refund(gi, 1, ""), 200);
      post("warehouse", operation("RELEASE", rt), 409);
      balance(0, 1, 0, 0);
    } finally {
      cleanup();
    }
  }

  @Test
  void stoppedSupplierAndVisibility() throws Exception {
    product(false);
    var supplier = new HashMap<String, Object>(
      Map.of(
        "id",
        id,
        "name",
        "移行試験用",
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
    try {
      call("admin", "partners", supplier, 200);
      String no = request(1);
      call("approver", "purchase-requests/" + no + "/approve", Map.of(), 200);
      var order = operation("ORDER", no, "partner", id, "warehouse", "E01", "bin", "A-01");
      post("purchasing", order, 200);
      supplier.put("stopped", true);
      call("admin", "partners", supplier, 200);
      assertThat(post("purchasing", order, 200)).isEqualTo(no);
      String next = request(1);
      call("approver", "purchase-requests/" + next + "/approve", Map.of(), 200);
      post(
        "purchasing",
        operation("ORDER", next, "partner", id, "warehouse", "E01", "bin", "A-01"),
        409
      );
      assertThat(call("purchasing", "logistics", null, 200))
        .contains(id)
        .doesNotContain(order.get("key").toString(), "payload");
      for (String role : List.of("approver", "west", "sales", "admin"))
        assertThat(call(role, "logistics", null, 200)).doesNotContain(id);
      call("accounting", "logistics", null, 403);
      store(receive(no, 1));
      balance(0, 0, 1, 0);
    } finally {
      cleanup();
      db.update("DELETE FROM partner_role WHERE partner_id=?", id);
      db.update("DELETE FROM partner WHERE id=?", id);
    }
  }

  @Test
  void concurrentReceiptReplay() throws Exception {
    product(false);
    try {
      String po = order(1);
      var data = operation("RECEIVE", po, "quantity", 1);
      var barrier = new java.util.concurrent.CyclicBarrier(2);
      java.util.concurrent.Callable<String> task = () -> {
        barrier.await();
        return post("warehouse", data, 200);
      };
      try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
        var a = pool.submit(task);
        var b = pool.submit(task);
        assertThat(a.get()).isEqualTo(b.get());
      }
      balance(1, 0, 0, 0);
      assertThat(
        db.queryForObject(
          "SELECT count(*) FROM logistics_event WHERE sku=? AND action='RECEIVE'",
          Integer.class,
          id
        )
      ).isOne();
    } finally {
      cleanup();
    }
  }

  String countAction(String role, Map<String, Object> body, int expected) throws Exception {
    String response = call(role, "logistics/counts", body, expected);
    return expected == 200 ? json.readTree(response).get("number").asString() : "";
  }

  String issue(String so) throws Exception {
    return countAction("warehouse", operation("SHORTAGE", so, "found", 0), 200);
  }

  String allocated() throws Exception {
    store(receive(order(1), 1));
    String so = sale(1);
    assertThat(reserve(so)).isEqualTo("RESERVED");
    return so;
  }

  String status(String number) {
    return db.queryForObject(
      "SELECT state FROM logistics_doc WHERE number=?",
      String.class,
      number
    );
  }

  @Test
  void shortageHoldsOrderAndBlocksStock() throws Exception {
    product(false);
    try {
      String so = allocated();
      var report = operation("SHORTAGE", so, "found", 0);
      countAction("sales", report, 403);
      String sc = countAction("warehouse", report, 200);
      assertThat(sc).startsWith("SC-");
      assertThat(countAction("warehouse", report, 200)).isEqualTo(sc);
      report.put("found", 1);
      countAction("warehouse", report, 409);
      assertThat(status(so)).isEqualTo("HOLD");
      balance(0, 0, 1, 0);
      post("sales", operation("RESERVE", so), 409);
      post("warehouse", operation("PICK", so), 409);
      post("warehouse", operation("SHIP", so), 409);
      post("warehouse", operation("RECEIVE", order(1), "quantity", 1), 409);
      assertThat(call("warehouse", "logistics", null, 200)).contains(sc, "frozen");
    } finally {
      cleanup();
    }
  }

  void extraShelf() {
    db.update("INSERT INTO shelf(warehouse,bin) VALUES ('E01',?)", id);
  }

  void supply(String bin, String serial) throws Exception {
    String req = request(1);
    call("approver", "purchase-requests/" + req + "/approve", Map.of(), 200);
    post(
      "purchasing",
      operation("ORDER", req, "partner", "HAZUKI", "warehouse", "E01", "bin", bin),
      200
    );
    String gr = post("warehouse", operation("RECEIVE", req, "quantity", 1, "serial", serial), 200);
    store(gr);
  }

  void dispose() {
    cleanup();
    db.update("DELETE FROM shelf WHERE warehouse='E01' AND bin=?", id);
  }

  @Test
  void competingReassignments() throws Exception {
    product(false);
    try {
      extraShelf();
      String a = allocated();
      issue(a);
      supply(id, "");
      String bin = id + "B";
      db.update("INSERT INTO shelf VALUES ('E01',?)", bin);
      supply(bin, "");
      String b = sale(1, "", "E01", bin);
      reserve(b);
      issue(b);
      var barrier = new java.util.concurrent.CyclicBarrier(2);
      try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
        var left = pool.submit(() -> {
          barrier.await();
          return exchange(
            "sales",
            "logistics/counts",
            operation("REASSIGN", a, "bin", id)
          ).statusCode();
        });
        var right = pool.submit(() -> {
          barrier.await();
          return exchange(
            "sales",
            "logistics/counts",
            operation("REASSIGN", b, "bin", id)
          ).statusCode();
        });
        assertThat(List.of(left.get(), right.get())).containsExactlyInAnyOrder(200, 409);
        assertThat(List.of(status(a), status(b))).containsExactlyInAnyOrder("RESERVED", "HOLD");
        assertThat(
          db.queryForObject(
            "SELECT reserved FROM inventory_balance WHERE sku=? AND bin=?",
            Integer.class,
            id,
            id
          )
        ).isOne();
      }
    } finally {
      dispose();
      db.update("DELETE FROM shelf WHERE bin=?", id + "B");
    }
  }

  @Test
  void explicitUnitChange() throws Exception {
    product(true);
    try {
      extraShelf();
      supply("A-01", "S1");
      supply(id, "S2");
      String so = sale(1, "S1", "E01", "A-01");
      reserve(so);
      issue(so);
      var change = operation("REASSIGN", so, "bin", id, "serial", "S2", "previousSerial", "S1");
      countAction("warehouse", change, 403);
      countAction("sales", change, 400);
      change.put("confirmed", true);
      assertThat(countAction("sales", change, 200)).isEqualTo(so);
      assertThat(countAction("sales", change, 200)).isEqualTo(so);
      assertThat(status(so)).isEqualTo("RESERVED");
      ship(so);
    } finally {
      dispose();
    }
  }

  String measure(String no, String action, int qty) throws Exception {
    countAction("warehouse", operation(action, no, "quantity", qty), 200);
    return status(no);
  }

  String spot(String bin) throws Exception {
    return countAction(
      "warehouse",
      operation("SPOT", null, "warehouse", "E01", "sku", id, "bin", bin),
      200
    );
  }

  @Test
  void cycleAndRecount() throws Exception {
    product(false);
    try {
      extraShelf();
      supply("A-01", "");
      supply(id, "");
      var start = operation(
        "CYCLE",
        null,
        "warehouse",
        "E01",
        "sku",
        id,
        "bins",
        List.of(id, "A-01")
      );
      String batch = countAction("warehouse", start, 200);
      var ids = db.queryForList(
        "SELECT number FROM stock_count WHERE batch=? ORDER BY bin",
        String.class,
        batch
      );
      assertThat(ids).hasSize(2);
      String a = ids.getFirst(),
        b = ids.getLast();
      assertThat(
        db.queryForObject(
          "SELECT counted IS NULL FROM stock_count WHERE number=?",
          Boolean.class,
          a
        )
      ).isTrue();
      assertThat(measure(a, "COUNT", 0)).isEqualTo("RECOUNT");
      countAction("warehouse", operation("COUNT", a, "quantity", 0), 409);
      assertThat(measure(a, "RECOUNT", 1)).isEqualTo("DISPUTED");
      assertThat(measure(a, "RECOUNT", 1)).isEqualTo("MATCHED");
      assertThat(status(b)).isEqualTo("FROZEN");
      post("sales", operation("RESERVE", sale(1, "", "E01", id)), 409);
      assertThat(measure(b, "COUNT", 1)).isEqualTo("MATCHED");
    } finally {
      dispose();
    }
  }

  @Test
  void serialScanOncePerRound() throws Exception {
    product(true);
    try {
      extraShelf();
      supply("A-01", "S-1");
      var start = operation(
        "CYCLE",
        null,
        "warehouse",
        "E01",
        "sku",
        id,
        "bins",
        List.of("A-01", id),
        "serial",
        "S-1"
      );
      var no = countAction("warehouse", start, 200);
      countAction("warehouse", operation("COUNT", no, "quantity", 1, "serial", "S-2"), 400);
      countAction("warehouse", operation("COUNT", no, "quantity", 1, "serial", "S-1"), 200);
      countAction("warehouse", operation("COUNT", no, "quantity", 1, "serial", "S-1"), 409);
      var other = db.queryForObject(
        "SELECT number FROM stock_count WHERE batch=? AND number<>?",
        String.class,
        no,
        no
      );
      countAction("warehouse", operation("COUNT", other, "quantity", 1, "serial", "S-1"), 409);
      countAction("warehouse", operation("COUNT", other, "quantity", 0), 200);
    } finally {
      dispose();
    }
  }

  void recount(String no, int n) throws Exception {
    assertThat(measure(no, "COUNT", n)).isEqualTo("RECOUNT");
    assertThat(measure(no, "RECOUNT", n)).isEqualTo("DIFFERENCE");
  }

  Map<String, Object> cause(String no, String cause) {
    return operation("RESOLVE", no, "cause", cause, "evidence", "現場確認");
  }

  long total() {
    return db.queryForObject(
      "SELECT sum(available+reserved+waiting+isolated) FROM inventory_balance WHERE sku=?",
      Long.class,
      id
    );
  }

  void failHistory(String action, String role, Map<String, Object> cmd) throws Exception {
    // action is a literal from this test suite. The SKU is generated ASCII.
    String name = "fail_" + id;
    db.execute(
      "ALTER TABLE logistics_event ADD CONSTRAINT " +
        name +
        " CHECK (action <> '" +
        action +
        "' OR sku <> '" +
        id +
        "') NOT VALID"
    );
    try {
      countAction(role, cmd, 500);
    } finally {
      db.execute("ALTER TABLE logistics_event DROP CONSTRAINT " + name);
    }
  }

  @Test
  void lossAfterShipmentAndRecovery() throws Exception {
    product(false);
    try {
      extraShelf();
      String so = allocated();
      supply(id, "");
      var report = operation("SHORTAGE", so, "found", 0);
      failHistory("SHORTAGE", "warehouse", report);
      assertThat(status(so)).isEqualTo("RESERVED");
      balance(0, 0, 0, 1);
      String no = countAction("warehouse", report, 200);
      var retry = operation("REASSIGN", so, "bin", id);
      failHistory("REASSIGN", "sales", retry);
      assertThat(status(so)).isEqualTo("HOLD");
      assertThat(total()).isEqualTo(2);
      countAction("sales", retry, 200);
      countAction("sales", retry, 200);
      ship(so);
      assertThat(status(no)).isEqualTo("FROZEN");
      recount(no, 0);
      countAction("warehouse", cause(no, "UNKNOWN"), 200);
      assertThat(status(no)).isEqualTo("DIFFERENCE");
      countAction("warehouse", cause(no, "LOSS"), 200);
      var approval = operation("APPROVE", no);
      countAction("warehouse", approval, 403);
      // Simulate an applicant subsequently granted the admin role.
      String admin = json
        .readTree(call("admin", "logistics", null, 200))
        .get("login")
        .asString();
      String proposer = db.queryForObject(
        "SELECT proposal_by FROM stock_count WHERE number=?",
        String.class,
        no
      );
      db.update("UPDATE stock_count SET proposal_by=? WHERE number=?", admin, no);
      countAction("admin", approval, 403);
      db.update("UPDATE stock_count SET proposal_by=? WHERE number=?", proposer, no);
      failHistory("APPROVE", "admin", approval);
      assertThat(status(no)).isEqualTo("REVIEW");
      assertThat(total()).isOne();
      countAction("admin", approval, 200);
      countAction("admin", approval, 200);
      countAction("admin", operation("APPROVE", no), 409);
      assertThat(total()).isZero();
      assertThat(status(so)).isEqualTo("SHIPPED");
    } finally {
      dispose();
    }
  }

  @Test
  void relocationBothOrNeither() throws Exception {
    product(false);
    try {
      extraShelf();
      String so = allocated();
      supply(id, "");
      var first = issue(so);
      countAction("sales", operation("REASSIGN", so, "bin", id), 200);
      var second = spot(id);
      recount(first, 0);
      recount(second, 2);
      var move = cause(first, "MISPLACED");
      move.put("paired", second);
      countAction("warehouse", move, 200);
      var approval = operation("APPROVE", first);
      failHistory("TRANSFER_IN", "admin", approval);
      assertThat(status(first)).isEqualTo("REVIEW");
      assertThat(status(second)).isEqualTo("REVIEW");
      balance(0, 0, 1, 0);
      assertThat(total()).isEqualTo(2);
      countAction("admin", approval, 200);
      balance(0, 0, 0, 0);
      assertThat(total()).isEqualTo(2);
      assertThat(status(second)).isEqualTo("CLOSED");
      ship(so);
      assertThat(total()).isOne();
    } finally {
      dispose();
    }
  }

  @Test
  void falseAlarmLeavesOtherShelfFrozen() throws Exception {
    product(false);
    try {
      extraShelf();
      var so = allocated();
      supply(id, "");
      var no = issue(so);
      countAction("sales", operation("REASSIGN", so, "bin", id), 200);
      var other = spot(id);
      assertThat(measure(no, "COUNT", 1)).isEqualTo("MATCHED");
      countAction("warehouse", cause(no, "FALSE_ALARM"), 200);
      assertThat(status(other)).isEqualTo("FROZEN");
      post("warehouse", operation("PICK", so), 409);
      assertThat(status(so)).isEqualTo("RESERVED");
      assertThat(total()).isEqualTo(2);
    } finally {
      dispose();
    }
  }

  @Test
  void cancellationAndReassignmentSerialize() throws Exception {
    product(false);
    try {
      extraShelf();
      String so = allocated();
      supply(id, "");
      issue(so);
      var barrier = new java.util.concurrent.CyclicBarrier(2);
      try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
        var left = pool.submit(() -> {
          barrier.await();
          return exchange(
            "sales",
            "logistics/counts",
            operation("REASSIGN", so, "bin", id)
          ).statusCode();
        });
        var right = pool.submit(() -> {
          barrier.await();
          return exchange("sales", "logistics", operation("CANCEL", so)).statusCode();
        });
        assertThat(left.get()).isIn(200, 409);
        assertThat(right.get()).isEqualTo(200);
      }
      assertThat(status(so)).isEqualTo("CANCELLED");
      assertThat(
        db.queryForObject("SELECT sum(reserved) FROM inventory_balance WHERE sku=?", Long.class, id)
      ).isZero();
      assertThat(total()).isEqualTo(2);
    } finally {
      dispose();
    }
  }

  @Test
  void damageAndMissingPosting() throws Exception {
    product(false);
    try {
      supply("A-01", "");
      var no = spot("A-01");
      measure(no, "COUNT", 1);
      var damage = cause(no, "DAMAGE");
      damage.put("quantity", 2);
      countAction("warehouse", damage, 409);
      damage.put("quantity", 1);
      countAction("warehouse", damage, 200);
      balance(0, 0, 1, 0);
      countAction("admin", operation("APPROVE", no), 200);
      balance(0, 1, 0, 0);
      var original = post(
        "warehouse",
        operation(
          "ADJUST",
          null,
          "warehouse",
          "E01",
          "bin",
          "A-01",
          "sku",
          id,
          "quantity",
          1,
          "reason",
          "入庫記録漏れ"
        ),
        200
      );
      no = spot("A-01");
      recount(no, 2);
      var missing = cause(no, "OMISSION");
      missing.put("original", no);
      countAction("warehouse", missing, 409);
      missing.put("original", original);
      countAction("warehouse", missing, 200);
      post("admin", operation("AUTHORIZE", original), 409);
      var approve = operation("APPROVE", no);
      countAction("admin", approve, 200);
      countAction("admin", approve, 200);
      post("admin", operation("AUTHORIZE", original), 409);
      balance(0, 1, 1, 0);
      assertThat(status(original)).isEqualTo("ADJUSTED");
    } finally {
      cleanup();
    }
  }

  String pricedOrder(int n, int price) throws Exception {
    String po = request(n);
    call("approver", "purchase-requests/" + po + "/approve", Map.of(), 200);
    var cmd = operation(
      "ORDER",
      po,
      "partner",
      "HAZUKI",
      "warehouse",
      "E01",
      "bin",
      "A-01",
      "unitPrice",
      price
    );
    post("purchasing", cmd, 200);
    post("purchasing", cmd, 200);
    cmd.put("unitPrice", price + 1);
    post("purchasing", cmd, 409);
    return po;
  }

  String pricedSale(int n, int price, String serial) throws Exception {
    return post(
      "sales",
      operation(
        "SALE",
        null,
        "warehouse",
        "E01",
        "bin",
        "A-01",
        "sku",
        id,
        "quantity",
        n,
        "partner",
        "HOKA",
        "serial",
        serial,
        "unitPrice",
        price
      ),
      200
    );
  }

  long amount(String kind) {
    return db.queryForObject(
      "SELECT coalesce(sum(amount),0) FROM journal WHERE sku=? AND kind=?",
      Long.class,
      id,
      kind
    );
  }

  @Test
  void valuationAndReturns() throws Exception {
    product(false);
    try {
      var po = pricedOrder(10, 1000);
      store(receive(po, 6));
      store(receive(po, 4));
      assertThat(amount("PURCHASE")).isEqualTo(10000);
      var so = pricedSale(6, 1500, "");
      reserve(so);
      assertThat(amount("ISSUE")).isZero();
      var gi = ship(so);
      assertThat(amount("ISSUE")).isEqualTo(6000);
      assertThat(amount("SALE")).isEqualTo(9000);
      store(receive(pricedOrder(2, 1300), 2));
      var next = pricedSale(2, 1600, "");
      reserve(next);
      ship(next);
      assertThat(amount("ISSUE")).isEqualTo(8200);
      post("warehouse", refund(gi, 1, ""), 200);
      assertThat(amount("RESTORE")).isEqualTo(1000);
      assertThat(amount("RETURN")).isEqualTo(1500);
      post(
        "sales",
        operation(
          "SALE",
          null,
          "warehouse",
          "E01",
          "bin",
          "A-01",
          "sku",
          id,
          "quantity",
          1,
          "partner",
          "HOKA"
        ),
        409
      );
    } finally {
      cleanup();
    }
  }

  @Test
  void ledgerFailureRollsBackShipping() throws Exception {
    product(false);
    try {
      store(receive(pricedOrder(1, 70), 1));
      String so = pricedSale(1, 90, "");
      reserve(so);
      post("warehouse", operation("PICK", so), 200);
      post("warehouse", operation("PACK", so), 200);
      var cmd = operation("SHIP", so);
      String name = "fail_" + id;
      db.execute(
        "ALTER TABLE journal ADD CONSTRAINT " +
          name +
          " CHECK (sku<>'" +
          id +
          "' OR kind<>'ISSUE') NOT VALID"
      );
      try {
        post("warehouse", cmd, 500);
      } finally {
        db.execute("ALTER TABLE journal DROP CONSTRAINT " + name);
      }
      balance(0, 0, 0, 1);
      assertThat(status(so)).isEqualTo("PACKED");
      assertThat(amount("SALE")).isZero();
      assertThat(
        db.queryForObject("SELECT count(*) FROM shipment_outbox WHERE sku=?", Integer.class, id)
      ).isZero();
      post("warehouse", cmd, 200);
      post("warehouse", cmd, 200);
      assertThat(
        db.queryForObject("SELECT count(*) FROM shipment_outbox WHERE sku=?", Integer.class, id)
      ).isOne();
      assertThat(amount("SALE")).isEqualTo(90);
      assertThat(amount("ISSUE")).isEqualTo(70);
    } finally {
      cleanup();
    }
  }

  @Test
  void individualCosts() throws Exception {
    product(true);
    try {
      for (int p : List.of(300, 700)) {
        String po = pricedOrder(1, p);
        store(post("warehouse", operation("RECEIVE", po, "quantity", 1, "serial", "S-" + p), 200));
      }
      var so = pricedSale(1, 800, "S-700");
      reserve(so);
      var gi = ship(so);
      assertThat(amount("ISSUE")).isEqualTo(700);
      post("warehouse", refund(gi, 1, "S-700"), 200);
      assertThat(amount("RESTORE")).isEqualTo(700);
    } finally {
      cleanup();
    }
  }

  @Test
  void roundedFinalIssue() throws Exception {
    product(false);
    try {
      store(receive(pricedOrder(1, 3), 1));
      store(receive(pricedOrder(1, 4), 1));
      for (int expected : List.of(4, 7)) {
        var so = pricedSale(1, 5, "");
        reserve(so);
        ship(so);
        assertThat(amount("ISSUE")).isEqualTo(expected);
      }
      balance(0, 0, 0, 0);
    } finally {
      cleanup();
    }
  }

  @Test
  void countedValue() throws Exception {
    product(false);
    try {
      extraShelf();
      store(receive(pricedOrder(3, 200), 3));
      String a = spot("A-01"),
        b = spot(id);
      recount(a, 2);
      recount(b, 1);
      var move = cause(a, "MISPLACED");
      move.put("paired", b);
      countAction("warehouse", move, 200);
      countAction("admin", operation("APPROVE", a), 200);
      assertThat(amount("GAIN") + amount("LOSS")).isZero();
      var no = spot("A-01");
      measure(no, "COUNT", 2);
      var damage = cause(no, "DAMAGE");
      damage.put("quantity", 1);
      countAction("warehouse", damage, 200);
      countAction("admin", operation("APPROVE", no), 200);
      assertThat(amount("LOSS")).isZero();
      no = spot(id);
      recount(no, 0);
      countAction("warehouse", cause(no, "LOSS"), 200);
      assertThat(amount("LOSS")).isZero();
      var cmd = operation("APPROVE", no);
      countAction("admin", cmd, 200);
      countAction("admin", cmd, 200);
      assertThat(amount("LOSS")).isEqualTo(200);
      var ad = post(
        "warehouse",
        operation(
          "ADJUST",
          null,
          "warehouse",
          "E01",
          "bin",
          "A-01",
          "sku",
          id,
          "quantity",
          1,
          "reason",
          "未反映"
        ),
        200
      );
      no = spot("A-01");
      recount(no, 3);
      var missing = cause(no, "OMISSION");
      missing.put("original", ad);
      countAction("warehouse", missing, 200);
      countAction("admin", operation("APPROVE", no), 200);
      assertThat(amount("GAIN")).isEqualTo(200);
    } finally {
      dispose();
    }
  }

  long payment(Map<String, Object> cmd) throws Exception {
    return json
      .readTree(call("accounting", "accounting", cmd, 200))
      .get("id")
      .asLong();
  }

  Map<String, Object> money(String action, String doc, int amount) {
    return operation(action, null, "document", doc, "amount", String.valueOf(amount));
  }

  @Test
  void trialAndCorrection() throws Exception {
    product(false);
    try {
      String po = pricedOrder(10, 1000);
      String first = receive(po, 6),
        second = receive(po, 4);
      store(first);
      store(second);
      var so = pricedSale(6, 1500, "");
      reserve(so);
      var gi = ship(so);
      var cash = money("COLLECT", gi, 9000);
      call("admin", "accounting", null, 403);
      call("warehouse", "accounting", cash, 403);
      call("accounting", "accounting", money("PAY", first, 1), 409);
      var invalid = money("COLLECT", gi, 1);
      for (String bad : List.of("0", "1.2", "-2", "1e3", "9223372036854775808")) {
        invalid.put("amount", bad);
        call("accounting", "accounting", invalid, 400);
      }
      long collected = payment(cash);
      assertThat(payment(cash)).isEqualTo(collected);
      cash.put("amount", "5000");
      call("accounting", "accounting", cash, 409);
      payment(money("PAY", first, 6000));
      long paid = payment(money("PAY", second, 1000));
      var reports = json.readTree(call("accounting", "accounting", null, 200)).get("reports");
      assertThat(reports.get("debit").asString()).isEqualTo("12000");
      assertThat(reports.get("credit").asString()).isEqualTo("12000");
      assertThat(reports.get("assets").asString()).isEqualTo("6000");
      assertThat(reports.get("liabilities").asString()).isEqualTo("3000");
      assertThat(reports.get("profit").asString()).isEqualTo("3000");
      assertThat(reports.get("cash").asString()).isEqualTo("2000");
      var undo = operation("REVERSE", null, "original", paid);
      var day = db.queryForObject(
        "SELECT closed_through FROM accounting_period",
        java.time.LocalDate.class
      );
      try {
        db.update(
          "UPDATE accounting_period SET closed_through=(now() AT TIME ZONE 'Asia/Tokyo')::date"
        );
        call("accounting", "accounting", undo, 409);
      } finally {
        db.update("UPDATE accounting_period SET closed_through=?", day);
      }
      payment(undo);
      call("accounting", "accounting", operation("REVERSE", null, "original", paid), 409);
      assertThat(amount("REVERSE")).isEqualTo(1000);
      post("warehouse", refund(gi, 1, ""), 200);
      assertThat(amount("REFUND")).isEqualTo(1500);
    } finally {
      cleanup();
    }
  }

  @Test
  void refundOnce() throws Exception {
    product(false);
    try {
      store(receive(pricedOrder(6, 1000), 6));
      String so = pricedSale(6, 1500, "");
      reserve(so);
      String gi = ship(so);
      var month = java.time.YearMonth.now(java.time.ZoneId.of("Asia/Tokyo"));
      String path = "accounting/bills?month=" + month;
      call("warehouse", path, null, 403);
      long first = payment(money("COLLECT", gi, 6000));
      assertThat(
        db.queryForObject("SELECT outstanding FROM open_items WHERE document=?", Long.class, gi)
      ).isEqualTo(3000);
      var bill = call("accounting", path, null, 200);
      assertThat(bill).contains(gi, "\"total\":\"9000\"");
      assertThat(call("accounting", path, null, 200)).isEqualTo(bill);
      payment(money("COLLECT", gi, 3000));
      post("warehouse", refund(gi, 1, ""), 200);
      assertThat(call("accounting", path, null, 200)).contains("\"total\":\"7500\"");
      call("accounting", "accounting", money("REPAY", gi, 1499), 409);
      var left = money("REPAY", gi, 1500);
      var right = money("REPAY", gi, 1500);
      var barrier = new java.util.concurrent.CyclicBarrier(2);
      try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
        var a = pool.submit(() -> {
          barrier.await();
          return exchange("accounting", "accounting", left).statusCode();
        });
        var b = pool.submit(() -> {
          barrier.await();
          return exchange("accounting", "accounting", right).statusCode();
        });
        assertThat(List.of(a.get(), b.get())).containsExactlyInAnyOrder(200, 409);
        long repaid = payment(a.get() == 200 ? left : right);
        call("accounting", "accounting", operation("REVERSE", null, "original", repaid), 409);
      }
      call("accounting", "accounting", operation("REVERSE", null, "original", first), 409);
      assertThat(amount("REPAY")).isEqualTo(1500);
      assertThat(
        db.queryForObject("SELECT refund FROM open_items WHERE document=?", Long.class, gi)
      ).isZero();
      assertThat(
        db.queryForObject("SELECT sum(units) FROM journal WHERE sku=?", Long.class, id)
      ).isOne();
      assertThat(
        db.queryForObject(
          "SELECT sum(CASE WHEN debit='BANK' THEN amount ELSE -amount END) FROM journal WHERE document=? AND settlement_id IS NOT NULL",
          Long.class,
          gi
        )
      ).isEqualTo(7500);
    } finally {
      cleanup();
    }
  }

  @Test
  void concurrentCollections() throws Exception {
    product(false);
    try {
      store(receive(pricedOrder(1, 60), 1));
      var so = pricedSale(1, 100, "");
      reserve(so);
      var gi = ship(so);
      var barrier = new java.util.concurrent.CyclicBarrier(2);
      try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
        java.util.concurrent.Callable<Integer> task = () -> {
          barrier.await();
          return exchange("accounting", "accounting", money("COLLECT", gi, 70)).statusCode();
        };
        var left = pool.submit(task);
        var right = pool.submit(task);
        assertThat(List.of(left.get(), right.get())).containsExactlyInAnyOrder(200, 409);
      }
      assertThat(amount("COLLECT")).isEqualTo(70);
      post("warehouse", refund(gi, 1, ""), 200);
      assertThat(amount("RETURN")).isEqualTo(30);
      assertThat(amount("REFUND")).isEqualTo(70);
      var paid = db.queryForObject("SELECT id FROM settlement WHERE document=?", Long.class, gi);
      payment(operation("REVERSE", null, "original", paid));
      assertThat(amount("REFUND_OFFSET")).isEqualTo(70);
    } finally {
      cleanup();
    }
  }

  @Test
  void legacyAndUnpricedMovements() throws Exception {
    product(false);
    try {
      String po = order(1);
      store(receive(po, 1));
      var priced = operation(
        "SALE",
        null,
        "warehouse",
        "E01",
        "bin",
        "A-01",
        "sku",
        id,
        "quantity",
        1,
        "partner",
        "HOKA",
        "unitPrice",
        100
      );
      post("sales", priced, 409);
      priced.put("unitPrice", 0);
      post("sales", priced, 400);
      priced.put("unitPrice", 100000001);
      post("sales", priced, 400);
      priced.put("unitPrice", 1.5);
      post("sales", priced, 400);
      assertThat(amount("PURCHASE")).isZero();
    } finally {
      cleanup();
    }
  }

  @Test
  void shortageDoesNotPost() throws Exception {
    product(false);
    try {
      extraShelf();
      String po = pricedOrder(1, 200);
      var first = receive(po, 1);
      assertThat(amount("PURCHASE")).isZero();
      store(first);
      String second = request(1);
      call("approver", "purchase-requests/" + second + "/approve", Map.of(), 200);
      post(
        "purchasing",
        operation(
          "ORDER",
          second,
          "partner",
          "HAZUKI",
          "warehouse",
          "E01",
          "bin",
          id,
          "unitPrice",
          200
        ),
        200
      );
      store(receive(second, 1));
      String so = pricedSale(1, 300, "");
      reserve(so);
      var no = issue(so);
      countAction("sales", operation("REASSIGN", so, "bin", id), 200);
      assertThat(
        db.queryForObject("SELECT count(*) FROM journal WHERE sku=?", Integer.class, id)
      ).isEqualTo(2);
      assertThat(amount("PURCHASE")).isEqualTo(400);
      assertThat(status(no)).isEqualTo("FROZEN");
      ship(so);
      assertThat(amount("ISSUE")).isEqualTo(200);
    } finally {
      dispose();
    }
  }
}
