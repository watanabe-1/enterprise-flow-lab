package lab.flow;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "CATALOG_WRITE_TESTS", matches = "true")
class PhaseOneMigrationTest {

  @Test
  void preservesPhaseOneProductsAndHistory(@Autowired DataSource source) {
    var db = new JdbcTemplate(source);
    // Generated identifier only. Never reuse a schema, even on a name collision.
    String schema = "upgrade_" + UUID.randomUUID().toString().replace("-", "");
    db.execute("CREATE SCHEMA " + schema);
    try {
      var baseline = Flyway.configure().dataSource(source).schemas(schema).target("3").load();
      assertThat(baseline.migrate().migrationsExecuted).isEqualTo(3);
      String product = schema + ".product";
      String audit = schema + ".product_audit";
      db.update(
        "INSERT INTO " + product + " (sku,name,serialized,version,retired) VALUES (?,?,?,?,?)",
        "MIG-015",
        "移行確認",
        false,
        1,
        true
      );
      db.update(
        "INSERT INTO " +
          audit +
          " (sku,actor,operation,before_data,after_data) " +
          "SELECT sku,?,?,to_jsonb(p) || jsonb_build_object('version',0,'retired',false),to_jsonb(p) " +
          "FROM " +
          product +
          " p WHERE sku=?",
        "migration-fixture",
        "RETIRE",
        "MIG-015"
      );
      String rows = "SELECT to_jsonb(p)::text FROM " + product + " p ORDER BY sku";
      String events = "SELECT to_jsonb(a)::text FROM " + audit + " a ORDER BY id";
      var products = db.queryForList(rows, String.class);
      var history = db.queryForList(events, String.class);
      assertThat(products).hasSize(6);
      assertThat(history).hasSize(1);
      var purchasing = Flyway.configure().dataSource(source).schemas(schema).target("5").load();
      assertThat(purchasing.migrate().migrationsExecuted).isEqualTo(2);
      String request = schema + ".purchase_request";
      String event = schema + ".purchase_event";
      for (String state : java.util.List.of("PENDING", "APPROVED")) {
        String number = db.queryForObject(
          "INSERT INTO " +
            request +
            " (applicant, organization, request_key, sku, quantity, state)" +
            " VALUES ('purchasing','EAST',?,'AC-001',10,?) RETURNING number",
          String.class,
          UUID.randomUUID(),
          state
        );
        String insert =
          "INSERT INTO " +
          event +
          " (number,sku,actor,organization,previous_state,current_state)" +
          " VALUES (?,'AC-001',?,'EAST',?,?)";
        db.update(insert, number, "purchasing", null, "PENDING");
        if ("APPROVED".equals(state)) db.update(insert, number, "approver", "PENDING", "APPROVED");
      }
      String requests = "SELECT to_jsonb(r)::text FROM " + request + " r ORDER BY number";
      String actions = "SELECT to_jsonb(e)::text FROM " + event + " e ORDER BY id";
      var documents = db.queryForList(requests, String.class);
      var transitions = db.queryForList(actions, String.class);
      assertThat(documents).hasSize(2);
      assertThat(transitions).hasSize(3);

      var logistics = Flyway.configure().dataSource(source).schemas(schema).target("8").load();
      assertThat(logistics.migrate().migrationsExecuted).isEqualTo(3);
      db.execute(
        """
        INSERT INTO %1$s.logistics_doc(number,kind,actor,partner_id,warehouse,bin,sku,serial,quantity,state)
        VALUES ('AD-99','ADJUSTMENT','warehouse',NULL,'E01','A-01','AC-001','',3,'ADJUSTED'),('SO-100','SALE','sales','HOKA','E01','A-01','AC-001','',1,'RESERVED');
        INSERT INTO %1$s.inventory_balance(warehouse,bin,sku,serial,available,reserved)
        VALUES ('E01','A-01','AC-001','',2,1);
        INSERT INTO %1$s.logistics_event(actor,action,request_key,payload,number,current_state,business_date,occurred_at,warehouse,bin,sku,serial,waiting,isolated,available,reserved)
        VALUES ('warehouse','ADJUST',gen_random_uuid(),'{}','AD-99','PROPOSED',CURRENT_DATE,now(),'E01','A-01','AC-001','',0,0,0,0),
        ('admin','AUTHORIZE',gen_random_uuid(),'{}','AD-99','ADJUSTED',CURRENT_DATE,now(),'E01','A-01','AC-001','',0,0,3,0),
        ('sales','SALE',gen_random_uuid(),'{}','SO-100','NEW',CURRENT_DATE,now(),'E01','A-01','AC-001','',0,0,0,0),
        ('sales','RESERVE',gen_random_uuid(),'{}','SO-100','RESERVED',CURRENT_DATE,now(),'E01','A-01','AC-001','',0,0,-1,1);
              """.formatted(schema)
      );
      String documentsSql =
        "SELECT to_jsonb(d)::text FROM " + schema + ".logistics_doc d ORDER BY number";
      String balancesSql =
        "SELECT to_jsonb(b)::text FROM " +
        schema +
        ".inventory_balance b ORDER BY warehouse,bin,sku,serial";
      String ledgerSql =
        "SELECT to_jsonb(e)::text FROM " + schema + ".logistics_event e ORDER BY id";
      var orders = db.queryForList(documentsSql, String.class);
      var balances = db.queryForList(balancesSql, String.class);
      var entries = db.queryForList(ledgerSql, String.class);
      assertThat(orders).hasSize(2);
      assertThat(balances).hasSize(1);
      assertThat(entries).hasSize(4);
      var latest = Flyway.configure().dataSource(source).schemas(schema).load();
      latest.migrate();
      latest.validate();
      assertThat(latest.migrate().migrationsExecuted).isZero();
      assertThat(db.queryForList(rows, String.class)).isEqualTo(products);
      assertThat(db.queryForList(events, String.class)).isEqualTo(history);
      assertThat(db.queryForList(requests, String.class)).isEqualTo(documents);
      assertThat(db.queryForList(actions, String.class)).isEqualTo(transitions);
      assertThat(db.queryForList(documentsSql, String.class)).isEqualTo(orders);
      assertThat(db.queryForList(balancesSql, String.class)).isEqualTo(balances);
      assertThat(db.queryForList(ledgerSql, String.class)).isEqualTo(entries);
    } finally {
      db.execute("DROP SCHEMA " + schema + " CASCADE");
    }
  }
}
