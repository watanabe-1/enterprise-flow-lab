package lab.flow.accounting;

import static lab.flow.accounting.Ledger.*;

import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/accounting/annual")
class AnnualClosing {

  private final JdbcTemplate db;
  private final TransactionTemplate tx;

  AnnualClosing(JdbcTemplate db, TransactionTemplate tx) {
    this.db = db;
    this.tx = tx;
  }

  record Command(int year) {}

  private LocalDate end(int year) {
    valid(year >= 1970 && year <= 2099);
    return LocalDate.of(year, 12, 31);
  }

  private void verify(LocalDate end) {
    // Empty months before the first posting precede the first possible monthly run.
    var start = end.withDayOfYear(1);
    require(
      db.queryForObject(
        """
        SELECT closed_through>=? AND EXISTS(SELECT 1 FROM close_run WHERE period_end=? AND approved_at IS NOT NULL)
        AND NOT EXISTS(
        SELECT 1 FROM generate_series(?::timestamp,?::timestamp,interval '1 month') m
        WHERE (m+interval '1 month')::date > (SELECT min(business_date) FROM journal)
        AND NOT EXISTS(SELECT 1 FROM close_run WHERE period_end=(m+interval '1 month')::date-1 AND approved_at IS NOT NULL))
        AND NOT EXISTS(SELECT 1 FROM close_problems WHERE period_end BETWEEN ? AND ?)
        FROM accounting_period WHERE singleton
        """,
        Boolean.class,
        end,
        end,
        start,
        end,
        start,
        end
      )
    );
  }

  private List<Map<String, Object>> carry(LocalDate end) {
    var rows = db.queryForList(
      """
      SELECT e.account,coalesce(a.name,'繰越利益') AS name,e.ending::text AS ending,o.balance::text AS opening
      FROM annual_expected e LEFT JOIN close_account a ON a.period_end=e.period_end AND a.code=e.account
      LEFT JOIN annual_opening o ON o.period_end=e.period_end AND o.code=e.account
      WHERE e.period_end=? ORDER BY e.account
      """,
      end
    );
    var expected = new HashSet<>(List.of("AR", "AP", "GOODS", "BANK", "REFUND", "RETAINED"));
    if (
      db.queryForObject(
        "SELECT EXISTS(SELECT 1 FROM close_account WHERE period_end=? AND code='WIP')",
        Boolean.class,
        end
      )
    ) expected.add("WIP");
    for (var row : rows) require(expected.remove(row.get("account")));
    require(expected.isEmpty());
    require(
      rows
        .stream()
        .allMatch(r -> r.get("opening") == null || r.get("opening").equals(r.get("ending")))
    );
    return rows;
  }

  @GetMapping
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Map<String, Object> report(@RequestParam int year) {
    var end = end(year);
    verify(end);
    var rows = carry(end);
    var months = db.queryForList(
      """
      SELECT m::date AS month,a.code,a.name,coalesce(t.carry,0)::text AS carry,
      coalesce(t.debit,0)::text AS debit,coalesce(t.credit,0)::text AS credit,coalesce(t.balance,0)::text AS balance
      FROM generate_series(?::timestamp,?::timestamp,interval '1 month') m
      LEFT JOIN close_run r ON r.period_end=(m+interval '1 month')::date-1
      JOIN close_account a ON a.period_end=coalesce(r.period_end,?)
      LEFT JOIN close_trial t ON t.period_end=r.period_end AND t.code=a.code
      ORDER BY m,a.code
      """,
      end.withDayOfYear(1),
      end,
      end
    );
    return Map.of(
      "year",
      year,
      "months",
      months,
      "carry",
      rows,
      "complete",
      rows.stream().allMatch(r -> r.get("opening") != null)
    );
  }

  @PostMapping
  public Map<String, Object> run(@RequestBody Command input, JwtAuthenticationToken who) {
    var end = end(input.year());
    verify(end);
    String login = who.getToken().getClaimAsString("preferred_username");
    // Each completed account survives interruption. A conflicting saved amount must not be overwritten.
    for (var row : carry(end)) {
      if (row.get("opening") != null) continue;
      tx.executeWithoutResult(status ->
        db.update(
          """
          INSERT INTO annual_opening(period_end,code,balance,recorded_by)
          SELECT period_end,account,ending,? FROM annual_expected WHERE period_end=? AND account=?
          ON CONFLICT(period_end,code) DO NOTHING
          """,
          login,
          end,
          row.get("account")
        )
      );
    }
    require(
      carry(end)
        .stream()
        .allMatch(r -> r.get("opening") != null)
    );
    return Map.of("year", input.year(), "complete", true);
  }
}
