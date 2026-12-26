package lab.flow.accounting;

import static org.assertj.core.api.Assertions.assertThat;

import lab.flow.catalog.TestIdentity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.web.client.RestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "STREAM_FIXTURE", matches = "true")
class StreamFixtureTest {

  @Test
  void closeBeforeDelivery(@Autowired JdbcTemplate db, @LocalServerPort int port) {
    assertThat(db.queryForObject("SELECT current_database()", String.class)).matches(
      "phase5_run_[a-f0-9]{16}"
    );
    assertThat(db.queryForObject("SELECT count(*) FROM logistics_event", Integer.class)).isZero();
    new ResourceDatabasePopulator(
      new ClassPathResource("closing.sql"),
      new ClassPathResource("shipments.sql")
    ).execute(db.getDataSource());
    var client = RestClient.create("http://localhost:" + port);
    for (String role : new String[] { "accounting", "admin" }) {
      var command = java.util.Map.of(
        "month",
        "2024-02",
        "action",
        role.equals("admin") ? "CLOSE" : "RUN"
      );
      client
        .post()
        .uri("/api/closing")
        .header("Authorization", TestIdentity.bearer(role))
        .body(command)
        .retrieve()
        .toBodilessEntity();
    }
    assertThat(
      db.queryForObject(
        "SELECT count(*) FROM shipment_outbox WHERE published_at IS NULL",
        Integer.class
      )
    ).isEqualTo(4);
    assertThat(
      db.queryForObject(
        "SELECT count(*) FROM close_run WHERE approved_at IS NOT NULL",
        Integer.class
      )
    ).isOne();
  }
}
