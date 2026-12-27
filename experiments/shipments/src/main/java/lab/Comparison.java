package lab;

import java.nio.file.*;
import java.sql.*;
import java.util.*;

public class Comparison {

  static List<String> query(Connection db, String sql) throws SQLException {
    var result = new ArrayList<String>();
    try (var stmt = db.prepareStatement(sql); var rows = stmt.executeQuery()) {
      while (rows.next()) result.add(rows.getString(1));
    }
    return result;
  }

  static void check(boolean ok, String message) {
    if (!ok) throw new IllegalStateException(message);
  }

  static void compare(Delivery flow, String stage) throws Exception {
    var db = flow.db;
    flow.replay(stage);
    var events = query(
      db,
      "SELECT message FROM arrivals WHERE source='KAFKA' AND decision IN ('APPLIED','DUPLICATE') ORDER BY id"
    );
    var accepted = query(
      db,
      "SELECT message FROM arrivals WHERE source='KAFKA' AND decision='APPLIED' ORDER BY shipment"
    );
    var missing = new TreeSet<>(flow.source.values());
    missing.removeAll(accepted);
    check(accepted.size() + missing.size() == flow.source.size(), "Unexpected shipment");
    try (var q = db.prepareStatement("SELECT count(*) FROM quarantine WHERE stage=?")) {
      q.setString(1, stage);
      try (var r = q.executeQuery()) {
        check(r.next() && r.getInt(1) == 2, "Expected two quarantines");
      }
    }
    var expected = query(
      db,
      """
      SELECT concat_ws('|',business_date,warehouse,sku,count(*),sum(quantity))
      FROM shipment_source GROUP BY business_date,warehouse,sku
      """
    )
      .stream()
      .sorted()
      .toList();
    var file = Files.createTempFile("shipments-", ".txt");
    Files.write(file, flow.source.values());
    int line = 0;
    for (String message : Files.readAllLines(file)) flow.record(stage, "FILE", ++line, message);
    check(
      new TreeSet<>(
        query(db, "SELECT message FROM arrivals WHERE source='FILE' AND decision='APPLIED'")
      ).equals(new TreeSet<>(flow.source.values())),
      "File details"
    );
    var result = Totals.compare(file, events, expected);
    try (
      var save = db.prepareStatement(
        "INSERT INTO comparison_result(stage,expected,observed,missing) VALUES(?,?,?,?)"
      )
    ) {
      save.setString(1, stage);
      save.setArray(2, db.createArrayOf("text", expected.toArray()));
      save.setArray(3, db.createArrayOf("text", result.toArray()));
      save.setArray(4, db.createArrayOf("text", missing.toArray()));
      save.executeUpdate();
    }
    System.out.println(
      stage + " deliveries=" + events.size() + " missing=" + missing.size() + " rows=" + result
    );
    if (stage.equals("GAP")) {
      check(missing.size() == 1 && missing.first().startsWith("GI-STREAM-2|"), "Missing shipment");
      check(
        result.contains("2024-02-28|E01|STREAM-LAB|1|3") && !result.equals(expected),
        "Expected visible gap"
      );
    } else {
      check(
        missing.isEmpty() &&
          result.equals(expected) &&
          result.contains("2024-02-28|E01|STREAM-LAB|2|5") &&
          result.contains("2024-02-29|E01|STREAM-LAB|1|4"),
        "Mismatch after retry"
      );
    }
  }

  public static void main(String[] args) throws Exception {
    String name = System.getenv("STREAM_DB");
    check(name != null && name.matches("phase5_run_[a-f0-9]{16}"), "Dedicated DB required");
    boolean first = args[0].equals("interrupt");
    try (
      var db = DriverManager.getConnection(
        "jdbc:postgresql://db:5432/" + name,
        "flow",
        System.getenv("DB_PASSWORD")
      );
      var flow = new Delivery(db, name, first)
    ) {
      check(flow.source.size() == 4, "Expected four shipments");
      if (first) {
        flow.relay("GI-STREAM-4", false);
        flow.relay("GI-STREAM-3", true);
        check(
          query(db, "SELECT shipment FROM shipment_outbox WHERE published_at IS NOT NULL").equals(
            List.of("GI-STREAM-4")
          ),
          "Outbox rollback"
        );
        System.out.println("Kafka acknowledged GI-STREAM-3; DB marker rolled back");
        return;
      }
      flow.relay("GI-STREAM-3", false);
      flow.relay("GI-LAB", false);
      flow.send(flow.source.get("GI-STREAM-3").replace("|3|2024-", "|300|2024-"));
      flow.send("GI-UNKNOWN|0|2024-02-28|E01|STREAM-LAB|2|2024-02-28T00:00:00Z");
      compare(flow, "GAP");
      check(
        query(
          db,
          "SELECT decision FROM arrivals WHERE source='KAFKA' AND shipment='GI-STREAM-3' ORDER BY id"
        ).equals(List.of("APPLIED", "DUPLICATE", "CONFLICT")),
        "Unexpected cross-codec replay of GI-STREAM-3"
      );
      check(
        query(db, "SELECT decision FROM arrivals WHERE source='KAFKA' ORDER BY id").equals(
          List.of("APPLIED", "APPLIED", "DUPLICATE", "APPLIED", "CONFLICT", "UNKNOWN")
        ),
        "Unexpected arrival decisions"
      );
      flow.relay("GI-STREAM-2", false);
      compare(flow, "LATE");
      flow.relay("GI-STREAM-2", false);
      compare(flow, "REPLAY");
      check(
        query(db, "SELECT count(*) FROM shipment_outbox WHERE published_at IS NULL").equals(
          List.of("0")
        ),
        "Pending delivery"
      );
      check(
        query(
          db,
          "SELECT count(*) FROM arrivals WHERE stage='REPLAY' AND decision='APPLIED'"
        ).equals(List.of("0")),
        "Replay applied twice"
      );
    }
  }
}
