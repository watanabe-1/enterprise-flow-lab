package lab.flow.inventory;

import java.time.*;
import java.util.*;
import lab.flow.calendar.BusinessCalendar;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
class DeliveryDates {

  private final JdbcTemplate db;

  DeliveryDates(JdbcTemplate db) {
    this.db = db;
  }

  @GetMapping("/api/calendar")
  public BusinessCalendar.Plan calendar(@RequestParam LocalDateTime time) {
    return BusinessCalendar.plan(time);
  }

  record Change(UUID key, String document, Integer revision, LocalDate due, String reason) {}

  record Actual(String document, LocalDate day, int units) {}

  record Revision(
    int revision,
    LocalDate due,
    String reason,
    String actor,
    OffsetDateTime recorded,
    int remainingAtDue
  ) {}

  record Schedule(
    String document,
    BusinessCalendar.Plan plan,
    List<Revision> history,
    List<Actual> actual,
    int remaining,
    boolean editable
  ) {}

  static Revision revision(
    int version,
    LocalDate due,
    String reason,
    String actor,
    OffsetDateTime recorded,
    int quantity,
    List<Actual> actual
  ) {
    int delivered = actual
      .stream()
      .filter(a -> !a.day().isAfter(due))
      .mapToInt(Actual::units)
      .sum();
    return new Revision(version, due, reason, actor, recorded, quantity - delivered);
  }

  // Scope comes from the authorized logistics query. Purchasing cannot see other orders.
  List<Schedule> list(String scope, Object[] args, boolean warehouse) {
    var movements = new HashMap<String, List<Actual>>();
    db.query(
      """
      SELECT d.number,e.number,e.business_date,CASE WHEN e.action='SHIP' THEN -e.reserved ELSE e.waiting END
      FROM logistics_doc d JOIN logistics_event e ON e.source=d.number
      """ +
        scope +
        " AND ((d.kind='ORDER' AND e.action='RECEIVE') OR (d.kind='SALE' AND e.action='SHIP')) ORDER BY e.id",
      r -> {
        movements
          .computeIfAbsent(r.getString(1), k -> new ArrayList<>())
          .add(new Actual(r.getString(2), r.getObject(3, LocalDate.class), r.getInt(4)));
      },
      args
    );
    var schedules = new LinkedHashMap<String, Schedule>();
    db.query(
      """
      SELECT d.number,d.quantity,d.state,e.occurred_at,e.actor,v.revision,v.due,v.reason,v.actor,v.recorded_at
      FROM logistics_doc d JOIN logistics_event e ON e.number=d.number AND e.action=d.kind
      LEFT JOIN delivery_date v ON v.document=d.number
      """ +
        scope +
        " AND d.kind IN ('ORDER','SALE') ORDER BY d.number,v.revision",
      r -> {
        String number = r.getString(1);
        int quantity = r.getInt(2);
        var schedule = schedules.get(number);
        if (schedule == null) {
          var recorded = r.getObject(4, OffsetDateTime.class);
          var plan = BusinessCalendar.plan(
            recorded.atZoneSameInstant(BusinessCalendar.TOKYO).toLocalDateTime()
          );
          var actual = movements.getOrDefault(number, List.of());
          var history = new ArrayList<Revision>();
          if (plan.earliest() != null) history.add(
            revision(0, plan.earliest(), "初回受付", r.getString(5), recorded, quantity, actual)
          );
          int remaining = quantity - actual.stream().mapToInt(Actual::units).sum();
          boolean cancelled = r.getString(3).equals("CANCELLED");
          schedule = new Schedule(
            number,
            plan,
            history,
            actual,
            cancelled ? 0 : remaining,
            warehouse && !cancelled && remaining > 0 && !history.isEmpty()
          );
          schedules.put(number, schedule);
        }
        if (r.getObject(6) != null) schedule
          .history()
          .add(
            revision(
              r.getInt(6),
              r.getObject(7, LocalDate.class),
              r.getString(8),
              r.getString(9),
              r.getObject(10, OffsetDateTime.class),
              quantity,
              schedule.actual()
            )
          );
      },
      args
    );
    return List.copyOf(schedules.values());
  }

  @PostMapping("/api/delivery-dates")
  @Transactional
  public Map<String, Integer> change(@RequestBody Change c, JwtAuthenticationToken who) {
    if (
      c.key() == null ||
      c.document() == null ||
      c.revision() == null ||
      c.revision() < 0 ||
      c.due() == null ||
      c.reason() == null ||
      c.reason().isBlank() ||
      c.reason().length() > 120
    ) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    String actor = who.getToken().getClaimAsString("preferred_username");
    db.queryForObject(
      "SELECT pg_advisory_xact_lock(hashtextextended(?,0))",
      Object.class,
      "schedule/" + actor + "/" + c.key()
    );
    var saved = db.query(
      "SELECT document,revision-1,due,reason FROM delivery_date WHERE actor=? AND request_key=?",
      (r, i) ->
        new Change(
          c.key(),
          r.getString(1),
          r.getInt(2),
          r.getObject(3, LocalDate.class),
          r.getString(4)
        ),
      actor,
      c.key()
    );
    if (!saved.isEmpty()) {
      if (!saved.getFirst().equals(c)) throw new ResponseStatusException(HttpStatus.CONFLICT);
    } else {
      var times = db.query(
        """
        SELECT e.occurred_at FROM logistics_doc d JOIN logistics_event e ON e.number=d.number AND e.action=d.kind
        WHERE d.number=? AND d.kind IN ('ORDER','SALE') AND d.state NOT IN ('CANCELLED','SHIPPED','RECEIVED') FOR UPDATE OF d
        """,
        (r, i) -> r.getObject(1, OffsetDateTime.class),
        c.document()
      );
      if (times.size() != 1) throw new ResponseStatusException(HttpStatus.CONFLICT);
      var plan = BusinessCalendar.plan(
        times.getFirst().atZoneSameInstant(BusinessCalendar.TOKYO).toLocalDateTime()
      );
      if (
        plan.earliest() == null ||
        c.due().isBefore(plan.earliest()) ||
        c.due().isBefore(LocalDate.now(BusinessCalendar.TOKYO)) ||
        !BusinessCalendar.open(c.due(), plan.revision())
      ) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
      int inserted = db.update(
        """
        INSERT INTO delivery_date(document,revision,due,reason,actor,request_key)
        SELECT ?,?, ?,?,?,? WHERE (SELECT coalesce(max(revision),0) FROM delivery_date WHERE document=?)=?
        """,
        c.document(),
        c.revision() + 1,
        c.due(),
        c.reason(),
        actor,
        c.key(),
        c.document(),
        c.revision()
      );
      if (inserted != 1) throw new ResponseStatusException(HttpStatus.CONFLICT);
    }
    return Map.of("revision", c.revision() + 1);
  }
}
