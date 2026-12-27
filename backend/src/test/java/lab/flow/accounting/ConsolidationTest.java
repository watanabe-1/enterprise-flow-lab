package lab.flow.accounting;

import static org.assertj.core.api.Assertions.*;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "CATALOG_WRITE_TESTS", matches = "true")
@Transactional
@Sql("/closing.sql")
class ConsolidationTest {

  @Autowired
  JdbcTemplate db;

  @Autowired
  Consolidation consolidation;

  @Autowired
  CloseSnapshot snapshot;

  private final JwtAuthenticationToken books = new JwtAuthenticationToken(
    Jwt.withTokenValue("test")
      .header("alg", "test")
      .claim("preferred_username", "accounting")
      .subject("accounting")
      .build()
  );

  Consolidation.Command report(String revision, String purchase, String paid) {
    return new Consolidation.Command(
      "SUBMIT",
      UUID.randomUUID(),
      "2024-02",
      "GI-LAB",
      revision,
      purchase,
      paid,
      "12000"
    );
  }

  @Test
  void reconcileThenEliminateWithoutChangingTheBooks() {
    // Only 6,000 has been collected on the 9,000 invoice.
    db.update("UPDATE settlement SET amount=6000 WHERE action='COLLECT'");
    db.update("UPDATE journal SET amount=6000 WHERE kind='COLLECT'");
    db.update("UPDATE settlement SET amount=4000 WHERE document='GR-LAB1'");
    db.update("UPDATE journal SET amount=4000 WHERE document='GR-LAB1' AND kind='PAY'");
    snapshot.capture(LocalDate.of(2024, 2, 29), "accounting");
    db.update(
      "INSERT INTO close_day(period_end,day,entries,turnover) SELECT period_end,day,sum(entries),sum(debit) FROM close_expected GROUP BY period_end,day"
    );
    db.update(
      "INSERT INTO close_line SELECT period_end,day,account,debit,credit FROM close_expected"
    );
    assertThat(db.queryForList("SELECT * FROM close_problems")).isEmpty();
    db.update("UPDATE close_run SET approved_at=now(),approved_by='admin'");
    var parent = db.queryForList("SELECT * FROM journal ORDER BY id");
    assertThat(consolidation.report("2024-02", books).get("matches").toString()).contains(
      "MISSING_SUB"
    );
    var first = report("0", "8100", "6000");
    assertThat(consolidation.submit(first, books)).isEqualTo(consolidation.submit(first, books));
    assertThat(consolidation.report("2024-02", books).get("matches").toString()).contains("VALUE");
    consolidation.submit(report("1", "9000", "7000"), books);
    assertThat(consolidation.report("2024-02", books).get("matches").toString()).contains(
      "BALANCE"
    );
    assertThat(db.queryForList("SELECT * FROM consolidated_trial")).isEmpty();
    consolidation.submit(report("2", "9000", "6000"), books);
    var subsidiary = db.queryForList("SELECT * FROM subsidiary_journal ORDER BY debit,credit");
    var result = consolidation.report("2024-02", books);
    assertThat(result.get("matches").toString()).contains("status=MATCH");
    assertThat(consolidation.report("2024-02", books)).isEqualTo(result);
    assertThat(
      db.queryForList(
        "SELECT consolidated FROM consolidated_trial WHERE code IN ('AR','AP','SALES','COST') ORDER BY code",
        Long.class
      )
    ).containsExactly(-5000L, 0L, 6000L, -12000L);
    assertThat(
      db.queryForObject("SELECT sum(consolidated) FROM consolidated_trial", Long.class)
    ).isZero();
    assertThat(db.queryForList("SELECT * FROM journal ORDER BY id")).isEqualTo(parent);
    assertThat(db.queryForList("SELECT * FROM subsidiary_journal ORDER BY debit,credit")).isEqualTo(
      subsidiary
    );
    assertThatThrownBy(() -> consolidation.submit(report("1", "9000", "6000"), books)).isInstanceOf(
      ResponseStatusException.class
    );
  }

  @Test
  void cannotSubmitBeforeApproval() {
    snapshot.capture(LocalDate.of(2024, 2, 29), "accounting");
    assertThatThrownBy(() -> consolidation.submit(report("0", "9000", "6000"), books)).isInstanceOf(
      ResponseStatusException.class
    );
    assertThat(db.queryForList("SELECT * FROM subsidiary_return")).isEmpty();
  }
}
