package lab.flow.accounting;

import static lab.flow.accounting.Ledger.*;

import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/consolidation")
class Consolidation {

  private final JdbcTemplate db;

  Consolidation(JdbcTemplate db) {
    this.db = db;
  }

  record Command(
    String action,
    UUID key,
    String month,
    String document,
    String revision,
    String purchase,
    String paid,
    String resale
  ) {}

  private long value(String s) {
    valid(s != null && s.matches("0|[1-9][0-9]{0,14}"));
    return Long.parseLong(s);
  }

  private LocalDate end(String month) {
    var period = MonthClosing.parse(month);
    valid(period.getYear() >= 1970 && period.getYear() <= 2099);
    return period.atEndOfMonth();
  }

  @PostMapping
  @Transactional
  public Map<String, String> submit(@RequestBody Command cmd, JwtAuthenticationToken user) {
    valid(
      "SUBMIT".equals(cmd.action()) &&
        cmd.key() != null &&
        cmd.document() != null &&
        cmd.document().matches("[A-Za-z0-9_-]{1,64}")
    );
    LocalDate day = end(cmd.month());
    String actor = user.getToken().getClaimAsString("preferred_username");
    long revision = value(cmd.revision()),
      purchase = value(cmd.purchase()),
      paid = value(cmd.paid()),
      resale = value(cmd.resale());
    valid(
      revision < Integer.MAX_VALUE &&
        paid <= purchase &&
        paid <= resale &&
        (purchase > 0 || (revision > 0 && resale == 0))
    );
    require(
      !db
        .queryForList(
          "SELECT period_end FROM close_run WHERE period_end=? AND approved_at IS NOT NULL FOR UPDATE",
          day
        )
        .isEmpty()
    );
    db.update(
      """
      INSERT INTO subsidiary_return(period_end,document,revision,purchase,paid,resale,actor,request_key)
      SELECT ?::date,?,?,?,?,?,?,? WHERE ?=(SELECT coalesce(max(revision),0) FROM subsidiary_return WHERE period_end=? AND document=?)
      ON CONFLICT DO NOTHING
      """,
      day,
      cmd.document(),
      (int) revision + 1,
      purchase,
      paid,
      resale,
      actor,
      cmd.key(),
      revision,
      day,
      cmd.document()
    );
    require(
      db.queryForObject(
        """
        SELECT EXISTS(SELECT 1 FROM subsidiary_return WHERE actor=? AND request_key=? AND
        (period_end,document,revision,purchase,paid,resale)=(?,?,?,?,?,?))
        """,
        Boolean.class,
        actor,
        cmd.key(),
        day,
        cmd.document(),
        revision + 1,
        purchase,
        paid,
        resale
      )
    );
    return Map.of("number", cmd.document() + " 第" + (revision + 1) + "版");
  }

  @GetMapping
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Map<String, Object> report(
    @RequestParam(required = false) String month,
    JwtAuthenticationToken user
  ) {
    var months = db.queryForList(
      "SELECT to_char(period_end,'YYYY-MM') FROM close_run WHERE approved_at IS NOT NULL ORDER BY period_end DESC",
      String.class
    );
    String selected = month == null ? (months.isEmpty() ? "" : months.getFirst()) : month;
    String actor = user.getToken().getClaimAsString("preferred_username");
    if (months.isEmpty()) return Map.of("login", actor, "months", months);
    valid(months.contains(selected));
    var day = end(selected);
    return Map.of(
      "login",
      actor,
      "months",
      months,
      "month",
      selected,
      "matches",
      db.queryForList(
        "SELECT document,sales::text,ar::text,purchase::text,ap::text,status FROM intercompany_match WHERE period_end=? ORDER BY document",
        day
      ),
      "history",
      db.queryForList(
        "SELECT document,revision,purchase::text,paid::text,resale::text,actor FROM subsidiary_return WHERE period_end=? ORDER BY document,revision DESC",
        day
      ),
      "trial",
      db.queryForList(
        "SELECT code,name,parent::text,subsidiary::text,adjustment::text,consolidated::text FROM consolidated_trial WHERE period_end=? ORDER BY code",
        day
      )
    );
  }
}
