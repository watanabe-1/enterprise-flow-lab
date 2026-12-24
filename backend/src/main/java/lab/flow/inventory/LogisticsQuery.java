package lab.flow.inventory;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;

@RestController
class LogisticsQuery {

  private final JdbcTemplate db;

  LogisticsQuery(JdbcTemplate db) {
    this.db = db;
  }

  @GetMapping("/api/logistics")
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Map<String, Object> view(JwtAuthenticationToken principal) {
    String login = principal.getToken().getClaimAsString("preferred_username");
    Set<String> roles = new HashSet<>();
    principal.getAuthorities().forEach(a -> roles.add(a.getAuthority()));
    boolean warehouse = roles.contains("ROLE_warehouse"),
      sales = roles.contains("ROLE_sales"),
      admin = roles.contains("ROLE_admin");
    boolean purchasing = roles.contains("ROLE_purchasing");
    String scope = """
    WHERE (? OR (? AND d.kind IN ('SALE','SHIPMENT','RETURN'))
    OR (? AND d.kind='ADJUSTMENT') OR (? AND d.kind='ORDER' AND d.actor=?))
    """;
    Object[] args = { warehouse, sales, admin, purchasing, login };
    var docs = db.queryForList(
      "SELECT d.* FROM logistics_doc d " + scope + " ORDER BY d.number",
      args
    );
    var events = db.queryForList(
      """
      SELECT e.id,e.actor,e.action,e.number,e.source,e.previous_state,e.current_state,e.business_date,e.occurred_at,
      e.warehouse,e.bin,e.sku,e.serial,e.waiting,e.isolated,e.available,e.reserved
      FROM logistics_event e JOIN logistics_doc d ON d.number=e.number
      """ +
        scope +
        " ORDER BY e.id DESC",
      args
    );
    var stock =
      warehouse || sales || admin
        ? db.queryForList(
            """
            SELECT *, waiting+isolated+available+reserved AS physical
            FROM inventory_balance ORDER BY warehouse,bin,sku,serial
            """
          )
        : List.of();
    return Map.of(
      "documents",
      docs,
      "events",
      events,
      "stock",
      stock,
      "login",
      login,
      "warehouse",
      warehouse,
      "sales",
      sales,
      "admin",
      admin,
      "purchasing",
      purchasing
    );
  }
}
