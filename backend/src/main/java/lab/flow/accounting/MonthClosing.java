package lab.flow.accounting;

import static lab.flow.accounting.Ledger.*;

import java.time.*;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/closing")
class MonthClosing {

  private final JdbcTemplate db;
  private final CloseSnapshot snapshot;
  private final DailyCloseJob job;
  private final ClosingReport report;
  private final TransactionTemplate tx;
  private final Clock clock;

  MonthClosing(
    JdbcTemplate db,
    CloseSnapshot snapshot,
    DailyCloseJob job,
    ClosingReport report,
    TransactionTemplate tx,
    Optional<Clock> clock
  ) {
    this.db = db;
    this.snapshot = snapshot;
    this.job = job;
    this.report = report;
    this.tx = tx;
    this.clock = clock.orElseGet(() -> Clock.system(ZoneId.of("Asia/Tokyo")));
  }

  record Command(String month, String action) {}

  static YearMonth parse(String month) {
    valid(month != null && month.matches("[1-9][0-9]{3}-(0[1-9]|1[0-2])"));
    return YearMonth.parse(month);
  }

  private boolean role(JwtAuthenticationToken who, String name) {
    return who
      .getAuthorities()
      .stream()
      .anyMatch(a -> a.getAuthority().equals("ROLE_" + name));
  }

  private LocalDate cutoff(boolean lock) {
    return db.queryForObject(
      "SELECT closed_through FROM accounting_period WHERE singleton" + (lock ? " FOR UPDATE" : ""),
      LocalDate.class
    );
  }

  private String next(LocalDate closed) {
    LocalDate first = closed.equals(LocalDate.of(1970, 1, 1))
      ? db.queryForObject("SELECT min(business_date) FROM journal", LocalDate.class)
      : closed.plusDays(1);
    if (first == null) return "";
    var month = YearMonth.from(first);
    return month.isBefore(YearMonth.now(clock)) ? month.toString() : "";
  }

  private String state(LocalDate end) {
    return db.queryForObject(
      """
      SELECT coalesce((SELECT CASE WHEN approved_at IS NOT NULL THEN 'CLOSED' ELSE
      (SELECT outcome FROM close_attempt WHERE period_end=? ORDER BY id DESC LIMIT 1) END
      FROM close_run WHERE period_end=?),'NEW')
      """,
      String.class,
      end,
      end
    );
  }

  private boolean participated(LocalDate end, String actor) {
    return db.queryForObject(
      """
      SELECT EXISTS(SELECT 1 FROM close_run WHERE period_end=? AND started_by=?
      UNION ALL SELECT 1 FROM close_attempt WHERE period_end=? AND actor=?)
      """,
      Boolean.class,
      end,
      actor,
      end,
      actor
    );
  }

  @GetMapping
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Map<String, Object> read(
    @RequestParam(required = false) String month,
    JwtAuthenticationToken who
  ) {
    String actor = who.getToken().getClaimAsString("preferred_username");
    var closed = cutoff(false);
    String next = next(closed);
    var months = db.queryForList(
      "SELECT to_char(period_end,'YYYY-MM') FROM close_run ORDER BY period_end DESC",
      String.class
    );
    var data = new LinkedHashMap<String, Object>();
    data.put("login", actor);
    data.put("closed", closed.equals(LocalDate.of(1970, 1, 1)) ? "" : closed.toString());
    data.put("next", next);
    data.put("months", months);
    if (month == null) month = !next.isEmpty() ? next : months.isEmpty() ? "" : months.getFirst();
    data.put("month", month);
    if (month.isEmpty()) return data;
    LocalDate end = parse(month).atEndOfMonth();
    valid(months.contains(month) || month.equals(next));
    data.put("state", state(end));
    data.put("canRun", role(who, "accounting"));
    data.put("canClose", role(who, "admin") && !participated(end, actor));
    data.put(
      "attempts",
      db.queryForList(
        "SELECT actor,started_at,finished_at,outcome FROM close_attempt WHERE period_end=? ORDER BY id",
        end
      )
    );
    data.put(
      "approval",
      db.queryForList(
        "SELECT approved_by,approved_at FROM close_run WHERE period_end=? AND approved_at IS NOT NULL",
        end
      )
    );
    data.putAll(report.values(end));
    return data;
  }

  @GetMapping("/{month}/csv")
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public ResponseEntity<byte[]> export(@PathVariable String month) {
    var end = parse(month).atEndOfMonth();
    require(state(end).equals("CLOSED") && report.problems(end).isEmpty());
    return ResponseEntity.ok()
      .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=closing-" + month + ".csv")
      .cacheControl(CacheControl.noStore())
      .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
      .body(report.csv(end));
  }

  @PostMapping
  @Transactional
  public Map<String, String> execute(@RequestBody Command cmd, JwtAuthenticationToken who) {
    boolean run = "RUN".equals(cmd.action());
    valid(run || "CLOSE".equals(cmd.action()));
    if (!role(who, run ? "accounting" : "admin")) throw new ResponseStatusException(
      HttpStatus.FORBIDDEN
    );
    var end = parse(cmd.month()).atEndOfMonth();
    String actor = who.getToken().getClaimAsString("preferred_username");
    // Only the nonblocking mutex lives in this transaction. Daily writes must commit independently.
    require(db.queryForObject("SELECT pg_try_advisory_xact_lock(4210404)", Boolean.class));
    var suspended = new TransactionTemplate(tx.getTransactionManager());
    suspended.setPropagationBehavior(Propagation.NOT_SUPPORTED.value());
    suspended.executeWithoutResult(s -> {
      boolean start = tx.execute(t -> prepare(end, actor, run));
      if (start) aggregate(end);
    });
    return Map.of("month", cmd.month(), "state", state(end));
  }

  private boolean prepare(LocalDate end, String actor, boolean run) {
    var closed = cutoff(true);
    var state = state(end);
    if (state.equals("CLOSED")) return false;
    require(next(closed).equals(YearMonth.from(end).toString()));
    if (!run) {
      require(
        state.equals("REVIEW") && !participated(end, actor) && report.problems(end).isEmpty()
      );
      require(
        db.update(
          "UPDATE close_run SET approved_by=?,approved_at=clock_timestamp() WHERE period_end=? AND approved_at IS NULL",
          actor,
          end
        ) == 1
      );
      db.update("UPDATE accounting_period SET closed_through=? WHERE singleton", end);
      return false;
    }
    if (state.equals("REVIEW")) return false;
    snapshot.capture(end, actor);
    finish(end, "INTERRUPTED");
    db.update("INSERT INTO close_attempt(period_end,actor) VALUES(?,?)", end, actor);
    return true;
  }

  private void aggregate(LocalDate end) {
    try {
      job.run(end);
    } catch (Exception error) {
      finish(end, "FAILED");
      throw new ResponseStatusException(
        HttpStatus.INTERNAL_SERVER_ERROR,
        "Daily close failed",
        error
      );
    }
    finish(end, "REVIEW");
  }

  private void finish(LocalDate end, String outcome) {
    db.update(
      "UPDATE close_attempt SET outcome=?,finished_at=clock_timestamp() WHERE period_end=? AND outcome='RUNNING'",
      outcome,
      end
    );
  }
}
