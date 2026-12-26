package lab.flow.planning;

import java.time.*;
import java.util.*;
import lab.flow.planning.PlanningHistory.Key;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
class PlanningController {

  private final PlanningHistory history;

  PlanningController(PlanningHistory history) {
    this.history = history;
  }

  @GetMapping("/api/planning")
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Map<String, Object> board(
    @RequestParam(required = false) LocalDate asOf,
    @RequestParam(defaultValue = "7") int lead,
    @RequestParam(defaultValue = "3") int safety,
    @RequestParam(defaultValue = "7") int review,
    JwtAuthenticationToken who
  ) {
    var today = LocalDate.now(ZoneId.of("Asia/Tokyo"));
    var cutoff = asOf == null ? today.minusDays(1) : asOf;
    if (
      !cutoff.isBefore(today) ||
      cutoff.getYear() < 1970 ||
      lead < 1 ||
      lead > 90 ||
      safety < 0 ||
      safety > 90 ||
      review < 1 ||
      review > 90
    ) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    boolean finance = who
      .getAuthorities()
      .stream()
      .anyMatch(a -> a.getAuthority().equals("ROLE_accounting"));
    boolean planner = who
      .getAuthorities()
      .stream()
      .anyMatch(a -> Set.of("ROLE_purchasing", "ROLE_admin").contains(a.getAuthority()));
    var start = cutoff.minusDays(Replenishment.WINDOW - 1);
    var end = cutoff.plusDays(review);
    var policy = new Replenishment.Policy(lead, safety, review);
    var inputs = history.through(start, cutoff);
    var plans = new LinkedHashMap<Key, Replenishment>();
    if (planner) inputs.forEach((key, input) ->
      plans.put(key, Replenishment.calculate(input, policy))
    );
    // Outcomes cannot enter the forecast, even during a historical replay.
    boolean evaluated = planner && end.isBefore(today);
    Map<Key, Long> actual = evaluated ? history.shipments(cutoff.plusDays(1), end) : Map.of();
    Map<Key, String> gross = finance ? history.gross(start, cutoff) : Map.of();
    var rows = new ArrayList<Map<String, Object>>();
    inputs.forEach((key, input) -> {
      var row = new LinkedHashMap<String, Object>();
      row.put("warehouse", key.warehouse());
      row.put("sku", key.sku());
      row.put("since", input.since());
      if (finance) row.put("gross", gross.get(key));
      if (planner) {
        var plan = plans.get(key);
        row.put("plan", plan);
        if (evaluated && plan.forecast() != null) {
          long units = actual.getOrDefault(key, 0L);
          row.put(
            "evaluation",
            Map.of("actual", units, "difference", units - plan.forecast().predicted())
          );
        }
      }
      rows.add(row);
    });
    return Map.of(
      "login",
      who.getToken().getClaimAsString("preferred_username"),
      "asOf",
      cutoff,
      "start",
      start,
      "end",
      end,
      "policy",
      policy,
      "planner",
      planner,
      "finance",
      finance,
      "rows",
      rows,
      "latest",
      today.minusDays(1)
    );
  }
}
