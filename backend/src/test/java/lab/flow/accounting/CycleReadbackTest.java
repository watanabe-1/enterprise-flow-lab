package lab.flow.accounting;

import static org.assertj.core.api.Assertions.*;

import java.util.*;
import lab.flow.catalog.TestIdentity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "CYCLE_READBACK", matches = "true")
class CycleReadbackTest {

  @Test
  void reportsAfterRestore(@Autowired JdbcTemplate db, @LocalServerPort int port) {
    assertThat(db.queryForObject("SELECT current_database()", String.class)).matches(
      "cycle_run_[a-f0-9]{16}"
    );
    var client = RestClient.builder()
      .baseUrl("http://localhost:" + port)
      .defaultHeader("Authorization", TestIdentity.bearer("accounting"))
      .build();
    var year = db.queryForObject(
      "SELECT extract(year FROM closed_through)::int FROM accounting_period",
      Integer.class
    );
    var annual = client
      .get()
      .uri("/api/accounting/annual?year=" + year)
      .retrieve()
      .body(Map.class);
    assertThat(annual.get("complete")).isEqualTo(true);
    var group = client
      .get()
      .uri("/api/consolidation?month=" + year + "-12")
      .retrieve()
      .body(Map.class);
    var trial = (List<?>) group.get("trial");
    assertThat(
      trial
        .stream()
        .map(row -> (Map<?, ?>) row)
        .filter(row -> "SALES".equals(row.get("code")))
        .findFirst()
        .orElseThrow()
        .get("consolidated")
    ).isEqualTo("-4000");
    var books = client.get().uri("/api/accounting").retrieve().body(Map.class);
    var reports = (Map<?, ?>) books.get("reports");
    assertThat(reports.get("assets")).isEqualTo("1400");
    assertThat(reports.get("profit")).isEqualTo("1400");
    assertThat(reports.get("cash")).isEqualTo("200");
  }
}
