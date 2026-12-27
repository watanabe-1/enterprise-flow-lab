package lab;

import java.sql.*;
import java.time.Duration;
import java.util.*;
import org.apache.kafka.clients.admin.*;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.*;
import org.apache.kafka.common.TopicPartition;

final class Delivery implements AutoCloseable {

  final Connection db;
  final String topic;
  final Map<String, String> source;
  final KafkaProducer<String, String> producer;

  Delivery(Connection db, String topic, boolean first) throws Exception {
    this.db = db;
    this.topic = topic;
    this.source = new TreeMap<>();
    try (
      var stmt = db.prepareStatement("SELECT * FROM shipment_source");
      var rows = stmt.executeQuery()
    ) {
      while (rows.next()) {
        String id = rows.getString("shipment");
        if (source.put(id, encode(rows)) != null) throw new IllegalStateException(
          "Repeated source " + id
        );
      }
    }
    var config = Map.<String, Object>of(
      "bootstrap.servers",
      "broker:9092",
      "request.timeout.ms",
      10000,
      "default.api.timeout.ms",
      30000
    );
    if (first) try (var admin = Admin.create(config)) {
      admin
        .createTopics(List.of(new NewTopic(topic, 1, (short) 1)))
        .all()
        .get();
    }
    var props = new HashMap<>(config);
    props.remove("default.api.timeout.ms");
    props.put("acks", "all");
    // Replay the same shipment across two codecs after the interrupted publish.
    props.put("compression.type", first ? "lz4" : "snappy");
    props.put("delivery.timeout.ms", 30000);
    producer = new KafkaProducer<>(
      props,
      new org.apache.kafka.common.serialization.StringSerializer(),
      new org.apache.kafka.common.serialization.StringSerializer()
    );
  }

  static String encode(ResultSet r) throws SQLException {
    return String.join(
      "|",
      r.getString("shipment"),
      r.getString("event_id"),
      r.getString("business_date"),
      r.getString("warehouse"),
      r.getString("sku"),
      r.getString("quantity"),
      r.getTimestamp("occurred_at").toInstant().toString()
    );
  }

  void send(String message) throws Exception {
    producer.send(new ProducerRecord<>(topic, message.split("[|]", 2)[0], message)).get();
  }

  void relay(String shipment, boolean interrupt) throws Exception {
    db.setAutoCommit(false);
    try (
      var lock = db.prepareStatement(
        "SELECT * FROM shipment_outbox WHERE shipment=? AND published_at IS NULL FOR UPDATE"
      );
      var mark = db.prepareStatement(
        "UPDATE shipment_outbox SET published_at=clock_timestamp() WHERE shipment=?"
      )
    ) {
      lock.setString(1, shipment);
      try (var r = lock.executeQuery()) {
        if (r.next()) {
          send(encode(r));
          if (interrupt) {
            db.rollback();
            return;
          }
          mark.setString(1, shipment);
          mark.executeUpdate();
        }
      }
      db.commit();
    } catch (Exception e) {
      db.rollback();
      throw e;
    } finally {
      db.setAutoCommit(true);
    }
  }

  // Re-read the complete bounded partition deliberately, including already applied offsets.
  void replay(String stage) throws SQLException {
    var props = Map.<String, Object>of(
      "bootstrap.servers",
      "broker:9092",
      "enable.auto.commit",
      false,
      "default.api.timeout.ms",
      30000
    );
    var partition = new TopicPartition(topic, 0);
    var parts = List.of(partition);
    try (
      var consumer = new KafkaConsumer<>(
        props,
        new org.apache.kafka.common.serialization.StringDeserializer(),
        new org.apache.kafka.common.serialization.StringDeserializer()
      )
    ) {
      consumer.assign(parts);
      long until = consumer.endOffsets(parts).get(partition);
      consumer.seek(partition, 0);
      long deadline = System.nanoTime() + Duration.ofSeconds(45).toNanos();
      while (consumer.position(partition) < until) {
        if (System.nanoTime() > deadline) throw new IllegalStateException("Kafka timeout");
        for (var r : consumer.poll(Duration.ofSeconds(1))) {
          if (r.offset() < until) record(stage, "KAFKA", r.offset(), r.value());
        }
      }
    }
  }

  void record(String stage, String channel, long position, String message) throws SQLException {
    String id = message.split("[|]", 2)[0];
    var expected = source.get(id);
    String decision =
      expected == null ? "UNKNOWN" : !expected.equals(message) ? "CONFLICT" : "APPLIED";
    try (
      var stmt = db.prepareStatement(
        """
        INSERT INTO arrivals(stage,source,position,message,shipment,decision)
        VALUES(?,?,?,?,?,?) ON CONFLICT(source,shipment) WHERE decision='APPLIED' DO NOTHING
        """
      )
    ) {
      stmt.setString(1, stage);
      stmt.setString(2, channel);
      stmt.setLong(3, position);
      stmt.setString(4, message);
      stmt.setString(5, id);
      stmt.setString(6, decision);
      if (stmt.executeUpdate() == 0) {
        stmt.setString(6, "DUPLICATE");
        stmt.executeUpdate();
      }
    }
  }

  public void close() {
    producer.close();
  }
}
