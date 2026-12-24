package lab.flow.inventory;

import static lab.flow.inventory.LogisticsService.*;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class StockGate {

  private final JdbcTemplate db;

  StockGate(JdbcTemplate db) {
    this.db = db;
  }

  // All paths lock the same row before testing for an active count.
  long lock(Line l) {
    db.update(
      "INSERT INTO inventory_balance(warehouse,bin,sku,serial) VALUES(?,?,?,?) ON CONFLICT DO NOTHING",
      l.warehouse(),
      l.bin(),
      l.sku(),
      l.serial()
    );
    return db.queryForObject(
      "SELECT waiting+isolated+available+reserved FROM inventory_balance WHERE warehouse=? AND bin=? AND sku=? AND serial=? FOR UPDATE",
      Long.class,
      l.warehouse(),
      l.bin(),
      l.sku(),
      l.serial()
    );
  }

  long open(Line l) {
    long physical = lock(l);
    check(
      !db.queryForObject(
        "SELECT EXISTS(SELECT 1 FROM stock_count WHERE warehouse=? AND bin=? AND sku=? AND serial=? AND closed_at IS NULL)",
        Boolean.class,
        l.warehouse(),
        l.bin(),
        l.sku(),
        l.serial()
      )
    );
    return physical;
  }

  void apply(Line l, long available, long reserved, long isolated) {
    check(
      db.update(
        """
        UPDATE inventory_balance SET available=available+?,reserved=reserved+?,isolated=isolated+?
        WHERE warehouse=? AND bin=? AND sku=? AND serial=?
        AND available+?>=0 AND reserved+?>=0 AND isolated+?>=0
        """,
        available,
        reserved,
        isolated,
        l.warehouse(),
        l.bin(),
        l.sku(),
        l.serial(),
        available,
        reserved,
        isolated
      ) == 1
    );
  }
}
