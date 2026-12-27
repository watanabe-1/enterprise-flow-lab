package lab.flow.inventory;

import static org.assertj.core.api.Assertions.*;

import java.time.*;
import java.util.*;
import lab.flow.production.Production;
import org.junit.jupiter.api.*;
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
class ProductionTest {

  @Autowired
  JdbcTemplate db;

  @Autowired
  Production production;

  @Autowired
  LogisticsService logistics;

  JwtAuthenticationToken user(String name) {
    var jwt = Jwt.withTokenValue("test")
      .header("alg", "test")
      .claim("preferred_username", name)
      .subject(name)
      .build();
    return new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_" + name)));
  }

  Map<String, String> command(String action, String... pairs) {
    var values = new HashMap<String, String>();
    values.put("action", action);
    values.put("key", UUID.randomUUID().toString());
    for (int i = 0; i < pairs.length; i += 2) values.put(pairs[i], pairs[i + 1]);
    return values;
  }

  String run(String login, Map<String, String> cmd) {
    return production.change(cmd, user(login)).get("number");
  }

  String movement(String action, String ref, Integer qty) {
    return logistics
      .execute(
        new LogisticsService.Command(
          action,
          UUID.randomUUID(),
          ref,
          null,
          null,
          null,
          null,
          qty,
          null,
          null,
          null
        ),
        "warehouse"
      )
      .number();
  }

  long value(String sql) {
    return db.queryForObject(sql, Long.class);
  }

  @BeforeEach
  void setup() {
    db.update(
      "INSERT INTO product(sku,name,serialized) VALUES ('PART-X','材料',false),('KIT-X','製品',false)"
    );
    db.update("INSERT INTO accounting_mode VALUES('PART-X',true)");
    db.update(
      """
      INSERT INTO logistics_doc(number,kind,actor,partner_id,warehouse,bin,sku,quantity,state)
      VALUES('PO-X','ORDER','purchasing','HAZUKI','E01','A-01','PART-X',4,'OPEN')
      """
    );
    db.update("INSERT INTO trade_price VALUES('PO-X',300)");
  }

  String receipt() {
    String doc = movement("RECEIVE", "PO-X", 2);
    movement("ACCEPT", doc, null);
    movement("STORE", doc, null);
    return doc;
  }

  String plan() {
    run(
      "admin",
      command("BOM", "product", "KIT-X", "component", "PART-X", "per", "2", "standard", "800")
    );
    return run(
      "admin",
      command(
        "PLAN",
        "product",
        "KIT-X",
        "quantity",
        "2",
        "partner",
        "HAZUKI",
        "warehouse",
        "E01",
        "bin",
        "A-01"
      )
    );
  }

  @Test
  void importedPartsToFinishedStock() {
    var contract = command("IMPORT", "order", "PO-X", "usd", "2.00", "rate", "150");
    run("purchasing", contract);
    String first = receipt(),
      second = receipt();
    var pay = command("PAY_USD", "receipt", first, "rate", "155");
    run("accounting", pay);
    run("accounting", pay);
    run("accounting", command("PAY_USD", "receipt", second, "rate", "145"));
    assertThat(value("SELECT balance FROM account_balances WHERE code='BANK'")).isEqualTo(800);
    assertThat(value("SELECT sum(outstanding) FROM open_items WHERE sku='PART-X'")).isZero();
    assertThat(value("SELECT amount FROM journal WHERE kind='FX_LOSS'")).isEqualTo(20);
    assertThat(value("SELECT amount FROM journal WHERE kind='FX_GAIN'")).isEqualTo(20);
    String order = plan();
    run("warehouse", command("START", "number", order));
    var finish = command("FINISH", "number", order, "labor", "300", "overhead", "200");
    run("warehouse", finish);
    run("warehouse", finish);
    assertThat(value("SELECT available FROM inventory_balance WHERE sku='PART-X'")).isZero();
    assertThat(value("SELECT available FROM inventory_balance WHERE sku='KIT-X'")).isEqualTo(2);
    assertThat(value("SELECT valuation FROM stock_value WHERE sku='KIT-X'")).isEqualTo(1700);
    assertThat(value("SELECT outstanding FROM open_items WHERE sku='KIT-X'")).isEqualTo(500);
    assertThat(production.board(user("accounting")).get("orders").toString()).contains(
      "variance=100",
      "material=1200"
    );
    assertThat(production.board(user("warehouse")).get("orders").toString()).contains(
      "actual=null"
    );
    db.update("UPDATE journal SET document='GR-LAB1' WHERE document=? AND kind='PURCHASE'", order);
    assertThat(db.queryForList("SELECT reason FROM production_problems", String.class)).contains(
      "BUILD_LINK"
    );
    db.update(
      "UPDATE journal SET document=?,sku='PART-X' WHERE document='GR-LAB1' AND debit='COST' AND kind='PURCHASE'",
      order
    );
    assertThat(db.queryForList("SELECT reason FROM production_problems", String.class)).contains(
      "BUILD_LINK"
    );
    db.update("UPDATE journal SET sku='KIT-X' WHERE document=? AND kind='PURCHASE'", order);
    checkClose();
    db.update("UPDATE bill_material SET standard=900 WHERE product='KIT-X'");
    assertThat(db.queryForList("SELECT reason FROM close_problems", String.class)).containsExactly(
      "BOM"
    );
    db.update("UPDATE bill_material SET standard=800 WHERE product='KIT-X'");
    db.update("UPDATE work_order SET partner='HOKA' WHERE number=?", order);
    assertThat(db.queryForList("SELECT reason FROM close_problems", String.class)).contains("PLAN");
    db.update("UPDATE work_order SET partner='HAZUKI' WHERE number=?", order);
    db.update("UPDATE work_order SET material=material+1");
    db.update("UPDATE import_payment SET rate=rate+1");
    assertThat(db.queryForList("SELECT reason FROM close_problems", String.class)).contains(
      "FX",
      "BUILD"
    );
    db.update("UPDATE import_contract SET rate=151");
    db.update("DELETE FROM import_payment WHERE receipt=?", first);
    assertThat(db.queryForList("SELECT reason FROM close_problems", String.class)).contains(
      "FX_CONTRACT",
      "FX_LINK",
      "SOURCE_LINK"
    );
    finish.put("overhead", "201");
    assertThatThrownBy(() -> run("warehouse", finish)).isInstanceOf(ResponseStatusException.class);
  }

  String supplied() {
    receipt();
    receipt();
    String order = plan();
    run("warehouse", command("START", "number", order));
    var issue = command("SUPPLY", "number", order);
    assertThat(run("warehouse", issue)).isEqualTo(run("warehouse", issue));
    assertThat(value("SELECT available FROM inventory_balance WHERE sku='PART-X'")).isZero();
    assertThat(value("SELECT balance FROM account_balances WHERE code='WIP'")).isEqualTo(1200);
    assertThat(value("SELECT count(*) FROM open_items WHERE sku='KIT-X'")).isZero();
    return order;
  }

  @Test
  void partialInspectionCarriesMaterialWithoutRecognizingFutureFees() {
    String order = supplied();
    var first = command("INSPECT", "number", order, "quantity", "1", "fee", "240");
    String doc = run("warehouse", first);
    assertThat(run("warehouse", first)).isEqualTo(doc);
    assertThat(value("SELECT balance FROM account_balances WHERE code='WIP'")).isEqualTo(600);
    assertThat(value("SELECT valuation FROM stock_value WHERE sku='KIT-X'")).isEqualTo(840);
    assertThat(value("SELECT outstanding FROM open_items WHERE sku='KIT-X'")).isEqualTo(240);
    assertThat(production.board(user("warehouse")).get("orders").toString()).contains("wip=null");
    checkClose();
    // Move the second receipt to the next month in the isolated fixture.
    String next = run(
      "warehouse",
      command("INSPECT", "number", order, "quantity", "1", "fee", "260")
    );
    for (String sql : List.of(
      "UPDATE subcontract_receipt SET accepted_on=? WHERE document=?",
      "UPDATE logistics_event SET business_date=? WHERE number=?",
      "UPDATE journal SET business_date=? WHERE document=?"
    ))
      db.update(sql, LocalDate.now(ZoneId.of("Asia/Tokyo")).plusMonths(1).withDayOfMonth(1), next);
    assertThat(value("SELECT balance FROM close_trial WHERE code='WIP'")).isEqualTo(600);
    assertThat(db.queryForList("SELECT * FROM close_problems")).isEmpty();
    assertThat(value("SELECT balance FROM account_balances WHERE code='WIP'")).isZero();
    assertThat(value("SELECT valuation FROM stock_value WHERE sku='KIT-X'")).isEqualTo(1700);
    assertThat(value("SELECT sum(outstanding) FROM open_items WHERE sku='KIT-X'")).isEqualTo(500);
    assertThat(production.board(user("accounting")).get("orders").toString()).contains(
      "state=RECEIVED",
      "variance=100"
    );
    db.update("UPDATE subcontract_receipt SET fee=241 WHERE document=?", doc);
    assertThat(db.queryForList("SELECT reason FROM close_problems", String.class)).contains(
      "INSPECT"
    );
  }

  @Test
  void yearEndIncludesUnreceivedMaterialInOpeningAssets() {
    supplied();
    var december = LocalDate.now(ZoneId.of("Asia/Tokyo")).withMonth(12).withDayOfMonth(31);
    checkClose(december);
    assertThat(value("SELECT ending FROM annual_expected WHERE account='WIP'")).isEqualTo(1200);
    db.update(
      "INSERT INTO annual_opening(period_end,code,balance,recorded_by) SELECT period_end,account,ending,'accounting' FROM annual_expected"
    );
    assertThat(value("SELECT balance FROM annual_opening WHERE code='WIP'")).isEqualTo(1200);
    assertThat(value("SELECT sum(balance) FROM annual_opening")).isZero();
  }

  @Test
  void suppliedPartsCannotBeIssuedTwice() {
    String order = supplied();
    assertThatThrownBy(() -> run("warehouse", command("SUPPLY", "number", order))).isInstanceOf(
      ResponseStatusException.class
    );
    assertThatThrownBy(() ->
      run("warehouse", command("FINISH", "number", order, "labor", "300", "overhead", "200"))
    ).isInstanceOf(ResponseStatusException.class);
    assertThatThrownBy(() ->
      run("warehouse", command("INSPECT", "number", order, "quantity", "3", "fee", "200"))
    ).isInstanceOf(ResponseStatusException.class);
    assertThat(value("SELECT count(*) FROM subcontract_receipt")).isZero();
  }

  void checkClose() {
    LocalDate day = LocalDate.now(ZoneId.of("Asia/Tokyo"));
    checkClose(day.withDayOfMonth(day.lengthOfMonth()));
  }

  void checkClose(LocalDate end) {
    db.update("INSERT INTO close_run(period_end,started_by) VALUES(?,'accounting')", end);
    db.update(
      """
      INSERT INTO close_input SELECT ?,id,business_date,debit,credit,amount,document,partner,sku,serial,units,event_id,settlement_id,kind FROM journal
      """,
      end
    );
    db.update(
      "INSERT INTO close_day(period_end,day,entries,turnover) SELECT period_end,day,sum(entries),sum(debit) FROM close_expected GROUP BY period_end,day"
    );
    db.update(
      "INSERT INTO close_line SELECT period_end,day,account,debit,credit FROM close_expected"
    );
    assertThat(db.queryForList("SELECT * FROM close_problems")).isEmpty();
  }

  @Test
  void insufficientCash() {
    run("purchasing", command("IMPORT", "order", "PO-X", "usd", "2", "rate", "150"));
    var pay = command("PAY_USD", "receipt", receipt(), "rate", "501");
    assertThatThrownBy(() -> run("accounting", pay)).isInstanceOf(ResponseStatusException.class);
    assertThat(value("SELECT count(*) FROM import_payment")).isZero();
  }

  @Test
  void insufficientMaterials() {
    receipt();
    String order = plan();
    run("warehouse", command("START", "number", order));
    assertThatThrownBy(() ->
      run("warehouse", command("FINISH", "number", order, "labor", "300", "overhead", "200"))
    ).isInstanceOf(ResponseStatusException.class);
    assertThat(value("SELECT available FROM inventory_balance WHERE sku='PART-X'")).isEqualTo(2);
  }

  @Test
  void stockDuringCount() {
    receipt();
    receipt();
    String order = plan();
    run("warehouse", command("START", "number", order));
    db.update(
      """
      INSERT INTO logistics_doc(number,kind,actor,warehouse,bin,sku,quantity,state)
      VALUES('COUNT-X','COUNT','warehouse','E01','A-01','PART-X',4,'OPEN')
      """
    );
    db.update(
      """
      INSERT INTO stock_count(number,batch,origin,warehouse,bin,sku,serial,baseline)
      VALUES('COUNT-X','B','SPOT','E01','A-01','PART-X','',4)
      """
    );
    rejectCompletion(order);
  }

  @Test
  void reservedParts() {
    receipt();
    receipt();
    var sale = logistics.execute(
      new LogisticsService.Command(
        "SALE",
        UUID.randomUUID(),
        null,
        "PART-X",
        "E01",
        "A-01",
        "HOKA",
        1,
        null,
        null,
        java.math.BigDecimal.TEN
      ),
      "sales"
    );
    movement("RESERVE", sale.number(), null);
    String order = plan();
    run("warehouse", command("START", "number", order));
    rejectCompletion(order);
    assertThat(value("SELECT reserved FROM inventory_balance WHERE sku='PART-X'")).isEqualTo(1);
  }

  void rejectCompletion(String order) {
    assertThatThrownBy(() ->
      run("warehouse", command("FINISH", "number", order, "labor", "300", "overhead", "200"))
    ).isInstanceOf(ResponseStatusException.class);
    assertThat(value("SELECT count(*) FROM journal WHERE kind='FINISH'")).isZero();
  }

  @Test
  void committedOrderSurvivesRetirement(@Autowired org.mybatis.spring.SqlSessionTemplate session) {
    receipt();
    receipt();
    String order = plan();
    db.update("UPDATE product SET retired=true WHERE sku='PART-X'");
    db.update("UPDATE partner_role SET stopped=true WHERE partner_id='HAZUKI' AND role='SUPPLIER'");
    // The direct fixture writes bypass MyBatis. Simulate a new request inside the rollback-only test.
    session.clearCache();
    run("warehouse", command("START", "number", order));
    run("warehouse", command("FINISH", "number", order, "labor", "300", "overhead", "200"));
    assertThat(value("SELECT available FROM inventory_balance WHERE sku='KIT-X'")).isEqualTo(2);
    assertThatThrownBy(() ->
      run(
        "admin",
        command(
          "PLAN",
          "product",
          "KIT-X",
          "quantity",
          "2",
          "partner",
          "HAZUKI",
          "warehouse",
          "E01",
          "bin",
          "A-01"
        )
      )
    ).isInstanceOf(ResponseStatusException.class);
  }

  @Test
  void unvaluedComponent() {
    db.update("UPDATE accounting_mode SET valued=false WHERE sku='PART-X'");
    assertThatThrownBy(this::plan).isInstanceOf(ResponseStatusException.class);
    assertThat(value("SELECT count(*) FROM bill_material")).isZero();
  }

  @Test
  void unvaluedProduct() {
    db.update("INSERT INTO accounting_mode VALUES('KIT-X',false)");
    assertThatThrownBy(this::plan).isInstanceOf(ResponseStatusException.class);
    assertThat(value("SELECT count(*) FROM bill_material")).isZero();
  }

  @Test
  void roleAndPrice() {
    var cmd = command("IMPORT", "order", "PO-X", "usd", "2", "rate", "149");
    assertThatThrownBy(() -> run("warehouse", cmd)).isInstanceOf(ResponseStatusException.class);
    assertThatThrownBy(() -> run("purchasing", cmd)).isInstanceOf(ResponseStatusException.class);
  }
}
