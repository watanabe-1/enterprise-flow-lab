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
class BudgetTest {

  @Autowired
  Budgets budgets;

  @Autowired
  JdbcTemplate db;

  private final JwtAuthenticationToken accountant = new JwtAuthenticationToken(
    Jwt.withTokenValue("test")
      .header("alg", "test")
      .claim("preferred_username", "accounting")
      .subject("accounting")
      .build()
  );

  Map<?, ?> row(String month, String code) {
    var rows = (List<?>) budgets.report(month, accountant).get("rows");
    return rows
      .stream()
      .map(r -> (Map<?, ?>) r)
      .filter(r -> code.equals(r.get("code")))
      .findFirst()
      .orElseThrow();
  }

  @Test
  void signedAmountsAndMissingBudget() {
    assertThat(row("2024-02", "SALES").get("variance")).isNull();
    db.update(
      "INSERT INTO monthly_budget(period_start,actor,request_key,sales,cost,depr,gain,loss) VALUES('2024-02-01','accounting',gen_random_uuid(),8000,6400,0,0,0)"
    );
    assertThat(row("2024-02", "SALES").get("variance")).isEqualTo("1000");
    assertThat(row("2024-02", "COST").get("variance")).isEqualTo("-400");
    assertThat(row("2024-02", "DEPR").get("variance")).isEqualTo("0");
    assertThat(row("2024-03", "SALES").get("actual")).isEqualTo("0");
    var details = (List<?>) budgets.report("2024-02", accountant).get("details");
    assertThat(details).hasSize(2);
    assertThat(details.toString()).contains("GI-LAB", "9000", "6000");
    db.update("UPDATE journal SET debit='SALES',credit='AR' WHERE kind='SALE'");
    assertThat(row("2024-02", "SALES").get("actual")).isEqualTo("-9000");
  }

  @Test
  void sameRequestCanReplayButCannotReplaceConfirmedPlan() {
    String next = YearMonth.now(ZoneId.of("Asia/Tokyo")).plusMonths(1).toString();
    var key = UUID.randomUUID();
    var command = new Budgets.Command("CONFIRM", key, next, "100", "60", "0", "0", "0");
    assertThat(budgets.confirm(command, accountant)).isEqualTo(
      budgets.confirm(command, accountant)
    );
    for (var retry : List.of(key, UUID.randomUUID()))
      assertThatThrownBy(() ->
        budgets.confirm(
          new Budgets.Command("CONFIRM", retry, next, "200", "60", "0", "0", "0"),
          accountant
        )
      ).isInstanceOf(ResponseStatusException.class);
    assertThat(row(next, "SALES").get("budget")).isEqualTo("100");
    assertThat(db.queryForObject("SELECT count(*) FROM journal", Integer.class)).isEqualTo(7);
  }

  @Test
  void rejectBackdatedPlan() {
    var cmd = new Budgets.Command(
      "CONFIRM",
      UUID.randomUUID(),
      "2024-02",
      "10",
      "2",
      "0",
      "0",
      "0"
    );
    assertThatThrownBy(() -> budgets.confirm(cmd, accountant)).isInstanceOf(
      ResponseStatusException.class
    );
    assertThat(db.queryForList("SELECT * FROM monthly_budget")).isEmpty();
  }
}
