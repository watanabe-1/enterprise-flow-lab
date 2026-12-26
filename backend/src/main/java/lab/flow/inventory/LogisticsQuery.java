package lab.flow.inventory;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;

@RestController
class LogisticsQuery {

  private final JdbcTemplate db;

  private final DeliveryDates dates;

  LogisticsQuery(JdbcTemplate db, DeliveryDates dates) {
    this.dates = dates;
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
    WHERE (? OR (? AND (d.kind IN ('SALE','SHIPMENT','RETURN') OR (d.kind='COUNT' AND d.source IS NOT NULL)))
    OR (? AND d.kind IN ('ADJUSTMENT','COUNT')) OR (? AND d.kind='ORDER' AND d.actor=?))
    """;
    Object[] args = { warehouse, sales, admin, purchasing, login };
    var docs = db.queryForList(
      "SELECT d.* FROM logistics_doc d " + scope + " ORDER BY d.number",
      args
    );
    var events = db.queryForList(
      """
      SELECT e.id,e.actor,e.action,e.number,e.source,e.previous_state,e.current_state,e.business_date,e.occurred_at,
      e.warehouse,e.bin,e.sku,e.serial,e.waiting,e.isolated,e.available,e.reserved,
      CASE WHEN e.action IN ('COUNT','RECOUNT') THEN (e.payload->>'quantity')::bigint END AS measurement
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
            SELECT b.*, waiting+isolated+available+reserved AS physical,
              sc.number IS NOT NULL AS frozen, CASE WHEN sc.number IS NULL THEN b.available ELSE 0 END AS sellable
            FROM inventory_balance b LEFT JOIN (SELECT * FROM stock_count WHERE closed_at IS NULL) sc
            USING(warehouse,bin,sku,serial) ORDER BY warehouse,bin,sku,serial
            """
          )
        : List.of();
    var counts =
      warehouse || admin
        ? db.queryForList(
            """
            SELECT sc.*,d.state,d.source,d.actor,d.quantity AS planned FROM stock_count sc JOIN logistics_doc d USING(number) ORDER BY sc.batch,sc.bin
            """
          )
        : List.of();
    return Map.of(
      "schedules",
      dates.list(scope, args, warehouse),
      "counts",
      counts,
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
