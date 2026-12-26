package lab.flow.inventory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ShipmentTotals {

  public record Total(String warehouse, String sku, long units) {}

  private final JdbcTemplate db;
  private final String sql;

  public ShipmentTotals(JdbcTemplate db) throws IOException {
    this.db = db;
    sql = new ClassPathResource("inventory/shipments.sql").getContentAsString(
      StandardCharsets.UTF_8
    );
  }

  public List<Total> between(LocalDate start, LocalDate end) {
    return db.query(
      sql,
      (r, row) -> new Total(r.getString("warehouse"), r.getString("sku"), r.getLong("units")),
      start,
      end,
      end
    );
  }
}
