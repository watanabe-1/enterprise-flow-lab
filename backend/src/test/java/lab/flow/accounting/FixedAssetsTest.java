package lab.flow.accounting;

import static org.assertj.core.api.Assertions.*;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "CATALOG_WRITE_TESTS", matches = "true")
@Transactional
@Sql("/closing.sql")
class FixedAssetsTest {

  @Autowired
  FixedAssets assets;

  @Autowired
  JdbcTemplate db;

  @Autowired
  CloseSnapshot snapshot;

  JwtAuthenticationToken user(String role) {
    var token = Jwt.withTokenValue("test")
      .header("alg", "test")
      .claim("preferred_username", role)
      .subject(role)
      .build();
    return new JwtAuthenticationToken(token, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
  }

  Map<String, String> acquire() {
    return Map.of(
      "action",
      "ACQUIRE",
      "key",
      UUID.randomUUID().toString(),
      "sku",
      "CLOSE-LAB",
      "warehouse",
      "E01",
      "bin",
      "A-01"
    );
  }

  @Test
  void transferAndDepreciateOncePerMonth() {
    var warehouse = user("warehouse");
    var books = user("accounting");
    var cmd = acquire();
    String number = assets.record(cmd, warehouse).get("number");
    assertThat(assets.record(cmd, warehouse).get("number")).isEqualTo(number);
    assertThat(
      db.queryForObject("SELECT available FROM inventory_balance WHERE sku='CLOSE-LAB'", Long.class)
    ).isEqualTo(3);
    assertThat(
      db.queryForObject("SELECT balance FROM account_balances WHERE code='FIXED'", Long.class)
    ).isEqualTo(1000);
    assertThat(assets.list(warehouse).get("assets").toString()).contains("cost=null");
    assertThat(db.queryForList("SELECT * FROM depreciation_schedule")).isEmpty();
    var start = Map.of(
      "action",
      "START",
      "key",
      UUID.randomUUID().toString(),
      "number",
      number,
      "months",
      "3"
    );
    assertThat(assets.record(start, books)).isEqualTo(assets.record(start, books));
    var first = YearMonth.now(ZoneId.of("Asia/Tokyo"));
    for (int i = 0; i < 4; i++) {
      var month = first.plusMonths(i).atEndOfMonth();
      assertThat(snapshot.capture(month, "accounting")).isTrue();
      assertThat(snapshot.capture(month, "again")).isFalse();
      db.update(
        "INSERT INTO close_day(period_end,day,entries,turnover) SELECT period_end,day,sum(entries),sum(debit) FROM close_expected WHERE period_end=? GROUP BY period_end,day",
        month
      );
      db.update(
        "INSERT INTO close_line SELECT period_end,day,account,debit,credit FROM close_expected WHERE period_end=?",
        month
      );
    }
    assertThat(
      db.queryForList(
        "SELECT amount FROM journal WHERE kind='DEPRECIATION' ORDER BY business_date",
        Long.class
      )
    ).containsExactly(333L, 333L, 334L);
    assertThat(
      db.queryForList(
        "SELECT balance FROM close_trial WHERE code='FIXED' ORDER BY period_end",
        Long.class
      )
    ).containsExactly(667L, 334L, 0L, 0L);
    assertThat(db.queryForList("SELECT * FROM close_problems")).isEmpty();
    assertThat(assets.list(books).get("assets").toString()).contains("remaining=0");
    db.update(
      "UPDATE journal SET amount=amount+1 WHERE kind='DEPRECIATION' AND business_date=?",
      first.atEndOfMonth()
    );
    assertThat(db.queryForList("SELECT reason FROM close_problems", String.class)).contains(
      "DEPRECIATION"
    );
  }

  @Test
  void accountantCannotIssueStock() {
    assertThatThrownBy(() -> assets.record(acquire(), user("accounting"))).isInstanceOf(
      ResponseStatusException.class
    );
    assertThat(db.queryForList("SELECT * FROM fixed_asset")).isEmpty();
  }
}
