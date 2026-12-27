package lab.flow.accounting;

import static lab.flow.accounting.Ledger.*;

import java.time.*;
import java.util.*;
import lab.flow.inventory.Assembly;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/assets")
class FixedAssets {

  private final JdbcTemplate db;
  private final Assembly assembly;
  private final Ledger ledger;
  private final JsonMapper json;

  FixedAssets(JdbcTemplate db, Assembly assembly, Ledger ledger, JsonMapper json) {
    this.db = db;
    this.assembly = assembly;
    this.ledger = ledger;
    this.json = json;
  }

  private boolean warehouse(JwtAuthenticationToken user) {
    return user
      .getAuthorities()
      .stream()
      .anyMatch(a -> a.getAuthority().equals("ROLE_warehouse"));
  }

  @GetMapping
  public Map<String, Object> list(JwtAuthenticationToken user) {
    return Map.of(
      "login",
      user.getToken().getClaimAsString("preferred_username"),
      "warehouse",
      warehouse(user),
      "assets",
      db.queryForList(
        """
        SELECT a.number,d.sku,d.warehouse,d.bin,a.acquired_on,a.started_on,a.months,
        CASE WHEN ? THEN a.cost::text END AS cost,
        CASE WHEN ? THEN t.total::text END AS depreciation,
        CASE WHEN ? THEN (a.cost-t.total)::text END AS remaining,t.last_month
        FROM fixed_asset a JOIN logistics_doc d USING(number)
        CROSS JOIN LATERAL (SELECT coalesce(sum(amount),0) AS total,max(business_date) AS last_month
          FROM journal WHERE document=a.number AND kind='DEPRECIATION') t
        ORDER BY a.acquired_on DESC,a.number
        """,
        !warehouse(user),
        !warehouse(user),
        !warehouse(user)
      )
    );
  }

  @PostMapping
  @Transactional
  public Map<String, String> record(
    @RequestBody Map<String, String> cmd,
    JwtAuthenticationToken user
  ) {
    String actor = user.getToken().getClaimAsString("preferred_username");
    boolean acquire = "ACQUIRE".equals(cmd.get("action"));
    valid(acquire || "START".equals(cmd.get("action")));
    String role = acquire ? "ROLE_warehouse" : "ROLE_accounting";
    if (
      user
        .getAuthorities()
        .stream()
        .noneMatch(a -> a.getAuthority().equals(role))
    ) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    valid(
      cmd
        .keySet()
        .equals(
          acquire
            ? Set.of("action", "key", "sku", "warehouse", "bin")
            : Set.of("action", "key", "number", "months")
        )
    );
    for (var v : cmd.values()) valid(v != null && v.matches("[A-Za-z0-9_.-]{1,64}"));
    valid(cmd.get("key").matches("[a-fA-F0-9]{8}(-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}"));
    var key = UUID.fromString(cmd.get("key"));
    String payload = json.writeValueAsString(cmd);
    db.queryForObject(
      "SELECT pg_advisory_xact_lock(hashtextextended(?,0))",
      Object.class,
      "asset/" + actor + "/" + key
    );
    var prior = db.query(
      "SELECT number,payload=CAST(? AS jsonb) FROM asset_request WHERE actor=? AND request_key=?",
      (r, i) -> {
        require(r.getBoolean(2));
        return r.getString(1);
      },
      payload,
      actor,
      key
    );
    if (!prior.isEmpty()) return Map.of("number", prior.getFirst());
    LocalDate day = LocalDate.now(ZoneId.of("Asia/Tokyo"));
    String number = cmd.get("number");
    if (acquire) {
      number = "FA-" + db.queryForObject("SELECT nextval('fixed_asset_number')", Long.class);
      String sku = cmd.get("sku");
      long event = assembly.capitalize(
        number,
        sku,
        cmd.get("warehouse"),
        cmd.get("bin"),
        actor,
        key,
        day
      );
      long cost = ledger.capitalize(event, number, sku, day, actor);
      db.update(
        "INSERT INTO fixed_asset(number,event_id,cost,acquired_on) VALUES(?,?,?,?)",
        number,
        event,
        cost,
        day
      );
    } else {
      valid(cmd.get("months").matches("[1-9][0-9]{0,2}"));
      int months = Integer.parseInt(cmd.get("months"));
      valid(months <= 600);
      ledger.guard(day);
      require(
        db.update(
          "UPDATE fixed_asset SET started_on=?,months=? WHERE number=? AND started_on IS NULL AND acquired_on<=? AND cost>=?",
          day,
          months,
          number,
          day,
          months
        ) == 1
      );
    }
    db.update(
      "INSERT INTO asset_request(actor,request_key,payload,number) VALUES(?,?,CAST(? AS jsonb),?)",
      actor,
      key,
      payload,
      number
    );
    return Map.of("number", number);
  }
}
