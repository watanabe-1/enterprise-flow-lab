package lab.flow.planning;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import lab.flow.planning.PlanningHistory.Key;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "CATALOG_WRITE_TESTS", matches = "true")
@Transactional
class PlanningHistoryTest {

  @Autowired
  PlanningHistory history;

  @Autowired
  JdbcTemplate db;

  void load(String name) {
    new ResourceDatabasePopulator(new ClassPathResource(name + ".sql")).execute(db.getDataSource());
  }

  @Test
  void manufacturingTransferDoesNotCreateSkuMargin() {
    load("closing");
    db.update(
      """
      INSERT INTO logistics_doc(number,kind,actor,partner_id,warehouse,bin,sku,quantity,state)
      VALUES('MO-TEST','BUILD','warehouse','HAZUKI','E01','A-01','CLOSE-LAB',2,'DONE')
      """
    );
    db.update(
      """
      INSERT INTO logistics_event(actor,action,request_key,payload,number,current_state,business_date,occurred_at,
      warehouse,bin,sku,serial,waiting,isolated,available,reserved)
      SELECT 'warehouse',kind,gen_random_uuid(),'{}','MO-TEST','DONE','2024-02-10','2024-02-10 10:00+09',
      'E01','A-01',sku,'',0,0,delta,0
      FROM (VALUES('CONSUME','AC-001',-4),('BUILD','CLOSE-LAB',2)) x(kind,sku,delta)
      """
    );
    db.update(
      """
      INSERT INTO journal(event_id,kind,document,sku,serial,business_date,actor,debit,credit,amount,units)
      SELECT e.id,x.kind,e.number,e.sku,e.serial,e.business_date,e.actor,x.debit,x.credit,x.amount,x.units
      FROM logistics_event e JOIN (VALUES ('CONSUME','MATERIAL','COST','GOODS',1200,-4),
      ('BUILD','PURCHASE','COST','AP',500,0),('BUILD','FINISH','GOODS','COST',1700,2))
      x(action,kind,debit,credit,amount,units) USING(action) WHERE e.number='MO-TEST'
      """
    );
    var day = LocalDate.of(2024, 2, 10);
    var material = new Key("E01", "AC-001");
    var product = new Key("E01", "CLOSE-LAB");
    assertThat(history.gross(day, day)).containsEntry(material, "0").containsEntry(product, "0");
    assertThat(history.gross(day, day.plusDays(2)))
      .containsEntry(material, "0")
      .containsEntry(product, "3000");
  }

  @Test
  void shipmentCutoffUsesBothBusinessDateAndTokyoMidnight() {
    load("planning");
    db.update(
      """
      INSERT INTO logistics_doc(number,kind,partner_id,actor,warehouse,bin,sku,quantity,state)
      SELECT 'EDGE-SO-'||i,'SALE','HOKA','sales','E01','A-01','PLAN-LAB',1,'SHIPPED'
      FROM generate_series(1,4) i
      """
    );
    db.update(
      """
      INSERT INTO logistics_doc(number,kind,source,partner_id,actor,warehouse,bin,sku,quantity,state)
      SELECT 'EDGE-'||i,'SHIPMENT','EDGE-SO-'||i,'HOKA','warehouse','E01','A-01','PLAN-LAB',1,'SHIPPED'
      FROM generate_series(1,4) i
      """
    );
    db.update(
      """
      INSERT INTO logistics_event(actor,action,request_key,payload,number,current_state,business_date,occurred_at,
      warehouse,bin,sku,serial,waiting,isolated,available,reserved)
      SELECT 'warehouse','SHIP',gen_random_uuid(),'{}','EDGE-'||i,'SHIPPED',d,ts,
      'E01','A-01','PLAN-LAB','',0,0,0,-1 FROM (VALUES
      (1,'2024-04-15'::date,'2024-04-15 14:59:59.999999+00'::timestamptz),
      (2,'2024-04-15','2024-04-15 15:00+00'),
      (3,'2024-04-16','2024-04-15 14:00+00'),
      (4,'2024-04-14','2024-04-14 14:00+00')) x(i,d,ts)
      """
    );
    var day = LocalDate.of(2024, 4, 15);
    var key = new Key("E01", "PLAN-LAB");
    assertThat(history.shipments(day, day)).containsEntry(key, 57L);
    assertThat(history.shipments(day.minusDays(1), day.minusDays(1))).containsEntry(key, 1L);
    assertThat(history.shipments(day.minusDays(2), day.minusDays(2))).doesNotContainKey(key);
  }

  @Test
  void shortageAndReleaseFollowTheirOwnDays() {
    load("planning");
    db.update(
      """
      INSERT INTO logistics_doc(number,kind,actor,warehouse,bin,sku,quantity,state) VALUES
      ('PLAN-B','SALE','sales','E01','A-01','PLAN-LAB',12,'HOLD'),
      ('PLAN-C','COUNT','warehouse','E01','A-01','PLAN-LAB',12,'CLOSED'),
      ('PLAN-D','SALE','sales','E01','A-01','PLAN-LAB',18,'HOLD')
      """
    );
    db.update(
      """
      INSERT INTO logistics_event(actor,action,request_key,payload,number,current_state,business_date,occurred_at,
      warehouse,bin,sku,serial,waiting,isolated,available,reserved)
      SELECT 'warehouse',action,gen_random_uuid(),'{}',doc,state,d,d::timestamp AT TIME ZONE 'Asia/Tokyo',
      'E01','A-01','PLAN-LAB','',0,0,delta,-delta FROM (VALUES
      ('RESERVE','PLAN-D','HOLD','2024-04-23'::date,0),
      ('RESERVE','PLAN-B','RESERVED','2024-04-24',-12),
      ('SHORTAGE','PLAN-C','FROZEN','2024-04-25',12),
      ('RESOLVE','PLAN-C','CLOSED','2024-04-29',0)) x(action,doc,state,d,delta)
      """
    );
    var start = LocalDate.of(2024, 4, 1);
    var key = new Key("E01", "PLAN-LAB");
    var frozen = history.through(start, start.plusDays(27)).get(key);
    assertThat(frozen.supply().sellable()).isZero();
    assertThat(frozen.supply().blocked()).isEqualTo(12);
    assertThat(frozen.days().get(22).holds()).isOne();
    assertThat(frozen.days().get(24).shortages()).isOne();
    assertThat(history.through(start, start.plusDays(28)).get(key).supply().sellable()).isEqualTo(
      12
    );
  }

  @Test
  void separateWarehousesAndEmptyDenominator() {
    load("planning");
    db.update(
      """
      INSERT INTO logistics_doc(number,kind,partner_id,actor,warehouse,bin,sku,quantity,state)
      VALUES ('PLAN-W','ORDER','HAZUKI','purchasing','W01','B-01','PLAN-LAB',3,'OPEN')
      """
    );
    db.update(
      """
      INSERT INTO logistics_event(actor,action,request_key,payload,number,current_state,business_date,occurred_at,
      warehouse,bin,sku,serial,waiting,isolated,available,reserved)
      VALUES ('purchasing','ORDER',gen_random_uuid(),'{}','PLAN-W','OPEN','2024-03-31','2024-03-31 09:00+09',
      'W01','B-01','PLAN-LAB','',0,0,0,0)
      """
    );
    var rows = history.through(LocalDate.of(2024, 4, 1), LocalDate.of(2024, 4, 28));
    var policy = new Replenishment.Policy(7, 3, 7);
    var east = Replenishment.calculate(rows.get(new Key("E01", "PLAN-LAB")), policy);
    var west = Replenishment.calculate(rows.get(new Key("W01", "PLAN-LAB")), policy);
    assertThat(east.forecast().proposal()).isEqualTo(14);
    assertThat(west.position()).isEqualTo(3);
    assertThat(west.turns()).isNull();
    assertThat(west.forecast().proposal()).isZero();
  }

  @Test
  void replayAcrossMidnight() {
    load("closing");
    load("shipments");
    var feb = LocalDate.of(2024, 2, 1);
    var key = new Key("E01", "STREAM-LAB");
    var before = history.through(feb, feb.plusDays(27)).get(key);
    assertThat(before.days()).hasSize(28);
    assertThat(before.days().getLast().shipped()).isEqualTo(5);
    assertThat(before.supply().reserved()).isEqualTo(4);
    assertThat(before.supply().sellable()).isZero();
    assertThat(before.supply().isolated()).isZero();
    var after = history.through(feb, feb.plusDays(28)).get(key);
    assertThat(after.days().getLast().shipped()).isEqualTo(4);
    assertThat(after.days().getLast().returned()).isOne();
    assertThat(after.supply().isolated()).isOne();
    assertThat(history.gross(feb, feb.plusDays(27)))
      .containsEntry(new Key("E01", "CLOSE-LAB"), "3000")
      .doesNotContainKey(key);
    assertThat(history.shipments(feb.plusDays(28), feb.plusDays(28))).containsEntry(key, 4L);
  }

  @Test
  void laterStateAndLaterTimestampsDoNotChangeHistory() {
    load("planning");
    var start = LocalDate.of(2024, 4, 1);
    var key = new Key("E01", "PLAN-LAB");
    var cutoff = start.plusDays(27);
    var before = history.through(start, cutoff);
    var plan = before.get(key);
    assertThat(plan.days()).hasSize(28);
    assertThat(
      plan
        .days()
        .stream()
        .mapToLong(d -> d.stock())
        .sum()
    ).isEqualTo(1120);
    assertThat(plan.supply().sellable()).isEqualTo(12);
    assertThat(plan.supply().inbound()).isEqualTo(8);
    db.update("UPDATE logistics_doc SET state='RECEIVED',processed=76 WHERE number='PLAN-PO'");
    db.update("UPDATE inventory_balance SET available=20 WHERE sku='PLAN-LAB'");
    db.update("UPDATE product SET retired=true WHERE sku='PLAN-LAB'");
    db.update(
      """
      INSERT INTO product_audit(sku,actor,operation,before_data,after_data,occurred_at)
      VALUES ('PLAN-LAB','admin','RETIRE','{}','{}','2024-04-29 00:00+09')
      """
    );
    db.update(
      """
      INSERT INTO logistics_event(actor,action,request_key,payload,number,source,current_state,business_date,occurred_at,
      warehouse,bin,sku,serial,waiting,isolated,available,reserved)
      SELECT 'warehouse','RECEIVE',gen_random_uuid(),'{}','PLAN-GR','PLAN-PO','WAITING',d,ts,
      'E01','A-01','PLAN-LAB','',4,0,0,0 FROM (VALUES
      ('2024-04-28'::date,'2024-04-29 00:00+09'::timestamptz),
      ('2024-04-29','2024-04-28 23:59+09')) x(d,ts)
      """
    );
    assertThat(history.through(start, cutoff)).isEqualTo(before);
    var later = history.through(start, cutoff.plusDays(1)).get(key);
    assertThat(later.retired()).isTrue();
    assertThat(later.supply().inbound()).isZero();
    assertThat(later.supply().waiting()).isEqualTo(8);
  }
}
