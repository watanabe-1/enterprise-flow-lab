package lab.flow.production;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import lab.flow.accounting.Imports;
import lab.flow.inventory.Assembly;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/production")
public class Production {

  private final JdbcTemplate db;
  private final Assembly assembly;
  private final Imports imports;
  private final JsonMapper json;

  Production(JdbcTemplate db, Assembly assembly, Imports imports, JsonMapper json) {
    this.db = db;
    this.assembly = assembly;
    this.imports = imports;
    this.json = json;
  }

  private static final Map<String, String> roles = Map.of(
    "IMPORT",
    "purchasing",
    "PAY_USD",
    "accounting",
    "BOM",
    "admin",
    "PLAN",
    "admin",
    "START",
    "warehouse",
    "SUPPLY",
    "warehouse",
    "INSPECT",
    "warehouse",
    "FINISH",
    "warehouse"
  );
  private static final Map<String, String> fields = Map.of(
    "IMPORT",
    "order usd rate",
    "PAY_USD",
    "receipt rate",
    "BOM",
    "product component per standard",
    "PLAN",
    "product quantity partner warehouse bin",
    "START",
    "number",
    "SUPPLY",
    "number",
    "INSPECT",
    "number quantity fee",
    "FINISH",
    "number labor overhead"
  );

  private static boolean role(JwtAuthenticationToken user, String name) {
    return user
      .getAuthorities()
      .stream()
      .anyMatch(a -> a.getAuthority().equals("ROLE_" + name));
  }

  private static void valid(boolean b) {
    if (!b) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
  }

  private static void require(boolean b) {
    if (!b) throw new ResponseStatusException(HttpStatus.CONFLICT);
  }

  private static int units(String s) {
    valid(s.matches("[1-9][0-9]{0,7}"));
    return Integer.parseInt(s);
  }

  private static BigDecimal decimal(String s) {
    valid(s.matches("(0|[1-9][0-9]{0,5})([.][0-9]{1,2})?"));
    BigDecimal n = new BigDecimal(s);
    valid(n.signum() > 0);
    return n;
  }

  private String login(JwtAuthenticationToken user) {
    return user.getToken().getClaimAsString("preferred_username");
  }

  @PostMapping
  @Transactional
  public Map<String, String> change(
    @RequestBody Map<String, String> cmd,
    JwtAuthenticationToken user
  ) {
    String actor = login(user);
    String action = cmd.get("action");
    valid(action != null && roles.containsKey(action));
    if (!role(user, roles.get(action))) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    valid(cmd.keySet().equals(Set.of(("action key " + fields.get(action)).split(" "))));
    for (String v : cmd.values()) valid(v != null && v.matches("[A-Za-z0-9_.-]{1,64}"));
    valid(cmd.get("key").matches("[a-fA-F0-9]{8}(-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}"));
    UUID key = UUID.fromString(cmd.get("key"));
    String payload = json.writeValueAsString(cmd);
    db.queryForObject(
      "SELECT pg_advisory_xact_lock(hashtextextended(?,0))",
      Object.class,
      "production/" + actor + "/" + key
    );
    var previous = db.query(
      "SELECT result,payload=CAST(? AS jsonb) FROM production_request WHERE actor=? AND request_key=?",
      (r, i) -> {
        require(r.getBoolean(2));
        return r.getString(1);
      },
      payload,
      actor,
      key
    );
    if (!previous.isEmpty()) return Map.of("number", previous.getFirst());
    LocalDate day = LocalDate.now(ZoneId.of("Asia/Tokyo"));
    String product = cmd.get("product");
    String number = cmd.get("number");
    switch (action) {
      case "IMPORT" -> {
        number = cmd.get("order");
        imports.bind(number, actor, decimal(cmd.get("usd")), decimal(cmd.get("rate")));
      }
      case "PAY_USD" -> {
        number = cmd.get("receipt");
        imports.pay(number, actor, key, decimal(cmd.get("rate")), day);
      }
      case "BOM" -> {
        number = product;
        assembly.registerParts(product, cmd.get("component"));
        db.update(
          "INSERT INTO bill_material VALUES(?,?,?,?)",
          product,
          cmd.get("component"),
          units(cmd.get("per")),
          units(cmd.get("standard"))
        );
      }
      case "PLAN" -> {
        int qty = units(cmd.get("quantity"));
        var materials = db.queryForList(
          "SELECT component,per_unit FROM bill_material WHERE product=?",
          product
        );
        require(materials.size() == 1);
        var m = materials.getFirst();
        valid((long) (int) m.get("per_unit") * qty <= Integer.MAX_VALUE);
        assembly.validate(product, (String) m.get("component"));
        assembly.site(cmd.get("partner"), cmd.get("warehouse"), cmd.get("bin"), day);
        number = "MO-" + db.queryForObject("SELECT nextval('work_order_number')", Long.class);
        db.update(
          "INSERT INTO work_order(number,product,quantity,partner,warehouse,bin,state) VALUES(?,?,?,?,?,?,'PLANNED')",
          number,
          product,
          qty,
          cmd.get("partner"),
          cmd.get("warehouse"),
          cmd.get("bin")
        );
      }
      case "START" -> require(
        db.update(
          "UPDATE work_order SET state='STARTED' WHERE number=? AND state='PLANNED'",
          number
        ) == 1
      );
      case "FINISH", "SUPPLY", "INSPECT" -> {
        var orders = db.queryForList(
          """
          SELECT w.*,b.component,b.per_unit FROM work_order w JOIN bill_material b USING(product)
          WHERE number=? AND state='STARTED' FOR UPDATE OF w
          """,
          number
        );
        require(orders.size() == 1);
        var w = orders.getFirst();
        int qty = (int) w.get("quantity");
        // Read balances in a fresh statement after taking the order lock.
        var balances = db.queryForList("SELECT * FROM subcontract_balance WHERE number=?", number);
        boolean inspect = action.equals("INSPECT");
        require(inspect ? balances.size() == 1 : balances.isEmpty());
        if (!action.equals("FINISH")) {
          int count = -qty * (int) w.get("per_unit");
          long fee = 0;
          long allocated = 0;
          String document = "SP-" + number;
          if (inspect) {
            var balance = balances.getFirst();
            int left = qty - ((Number) balance.get("accepted")).intValue();
            count = units(cmd.get("quantity"));
            require(count <= left);
            fee = units(cmd.get("fee"));
            allocated = ((BigDecimal) balance.get("remaining"))
              .multiply(BigDecimal.valueOf(count))
              .divide(BigDecimal.valueOf(left), 0, java.math.RoundingMode.HALF_UP)
              .longValueExact();
            document = "QC-" + db.queryForObject("SELECT nextval('inspection_number')", Long.class);
          }
          long material = assembly.subcontract(
            document,
            inspect ? "SP-" + number : null,
            (String) w.get("partner"),
            (String) w.get("warehouse"),
            (String) w.get("bin"),
            (String) w.get(inspect ? "product" : "component"),
            count,
            allocated,
            fee,
            actor,
            key,
            day
          );
          if (inspect) db.update(
            "INSERT INTO subcontract_receipt(document,number,accepted_on,quantity,material,fee) VALUES(?,?,?,?,?,?)",
            document,
            number,
            day,
            count,
            material,
            fee
          );
          else db.update(
            "INSERT INTO subcontract_issue(number,document,material,issued_on) VALUES(?,?,?,?)",
            number,
            document,
            material,
            day
          );
          number = document;
          break;
        }
        long labor = units(cmd.get("labor")),
          overhead = units(cmd.get("overhead"));
        long cost = assembly.finish(
          number,
          (String) w.get("product"),
          (String) w.get("component"),
          qty * (int) w.get("per_unit"),
          qty,
          (String) w.get("partner"),
          (String) w.get("warehouse"),
          (String) w.get("bin"),
          labor,
          overhead,
          actor,
          key,
          day
        );
        db.update(
          "UPDATE work_order SET material=?,labor=?,overhead=?,state='DONE' WHERE number=?",
          cost,
          labor,
          overhead,
          number
        );
      }
      default -> throw new IllegalStateException();
    }
    db.update(
      "INSERT INTO production_request(actor,request_key,payload,result) VALUES(?,?,CAST(? AS jsonb),?)",
      actor,
      key,
      payload,
      number
    );
    return Map.of("number", number);
  }

  @ExceptionHandler(DuplicateKeyException.class)
  @ResponseStatus(HttpStatus.CONFLICT)
  void duplicate() {}

  @GetMapping
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Map<String, Object> board(JwtAuthenticationToken user) {
    String actor = login(user);
    var actions = roles
      .keySet()
      .stream()
      .filter(k -> role(user, roles.get(k)))
      .sorted()
      .toList();
    var board = new HashMap<String, Object>();
    board.put("login", actor);
    board.put("actions", actions);
    boolean accounting = role(user, "accounting");
    boolean manager = role(user, "admin");
    if (accounting || role(user, "purchasing")) board.put(
      "contracts",
      db.queryForList(
        """
        SELECT o.number,o.sku,p.unit_price::text,c.usd::text,c.rate::text,d.number AS receipt,d.quantity,d.state,
        i.outstanding::text,x.rate::text AS paid_rate,s.amount::text AS paid,(s.amount-x.booked)::text AS difference
        FROM logistics_doc o JOIN trade_price p USING(number)
        LEFT JOIN import_contract c ON c.order_no=o.number
        LEFT JOIN logistics_doc d ON d.source=c.order_no AND d.kind='RECEIPT'
        LEFT JOIN open_items i ON i.document=d.number
        LEFT JOIN import_payment x ON x.receipt=d.number AND ?
        LEFT JOIN settlement s ON s.id=x.payment
        WHERE o.kind='ORDER' AND ((? AND c.order_no IS NOT NULL) OR (o.actor=? AND (c.order_no IS NOT NULL OR o.processed=0)))
        ORDER BY o.number,d.number
        """,
        accounting,
        accounting,
        actor
      )
    );
    if (manager || accounting || role(user, "warehouse")) {
      board.put(
        "boms",
        db.queryForList(
          "SELECT product,component,per_unit,CASE WHEN ? THEN standard::text END AS standard FROM bill_material ORDER BY product",
          manager || accounting
        )
      );
      board.put(
        "orders",
        db.queryForList(
          """
          SELECT w.number,w.product,CASE WHEN v.accepted=w.quantity THEN 'RECEIVED'
          WHEN v.number IS NOT NULL THEN 'SUPPLIED' ELSE w.state END AS state,
          v.accepted,v.issued_on,CASE WHEN ? THEN v.remaining::text END AS wip,
          w.partner,w.warehouse,w.bin,w.quantity,b.component,b.per_unit*w.quantity AS required,
          CASE WHEN ? THEN w.material::text END AS material,w.labor::text,w.overhead::text,
          CASE WHEN ? THEN coalesce(w.material+w.labor+w.overhead,v.material-v.remaining+v.fees)::text END AS actual,
          CASE WHEN ? THEN (b.standard*coalesce(v.accepted,w.quantity))::text END AS planned,
          CASE WHEN ? THEN coalesce(w.material+w.labor+w.overhead-b.standard*w.quantity,
            v.material-v.remaining+v.fees-b.standard*v.accepted)::text END AS variance
          FROM work_order w JOIN bill_material b USING(product)
          LEFT JOIN subcontract_balance v USING(number) ORDER BY w.number
          """,
          manager || accounting,
          manager || accounting,
          manager || accounting,
          manager || accounting,
          manager || accounting
        )
      );
      board.put(
        "inspections",
        db.queryForList(
          """
          SELECT number,document,accepted_on,quantity,fee::text,CASE WHEN ? THEN material::text END AS material
          FROM subcontract_receipt ORDER BY accepted_on,document
          """,
          manager || accounting
        )
      );
    }
    return board;
  }
}
