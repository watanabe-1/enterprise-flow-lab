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
      var latest = Flyway.configure().dataSource(source).schemas(schema).load();
      latest.migrate();
      latest.validate();
      assertThat(latest.migrate().migrationsExecuted).isZero();
      assertThat(db.queryForList(rows, String.class)).isEqualTo(products);
      assertThat(db.queryForList(events, String.class)).isEqualTo(history);
    } finally {
      db.execute("DROP SCHEMA " + schema + " CASCADE");
    }
  }
}
