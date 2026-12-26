package lab.flow.planning;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class PlanningHistory {

  record Key(String warehouse, String sku) {}

  record Day(LocalDate day, long shipped, long returned, long holds, long shortages, long stock) {}

  record Supply(
    long sellable,
    long blocked,
    long reserved,
    long isolated,
    long waiting,
    long inbound
  ) {}

  record Series(LocalDate since, boolean retired, Supply supply, List<Day> days) {}

  private final JdbcTemplate db;
  private final String sql;

  PlanningHistory(JdbcTemplate db) throws IOException {
    this.db = db;
    sql = new ClassPathResource("planning/history.sql").getContentAsString(StandardCharsets.UTF_8);
  }

  Map<Key, Series> through(LocalDate start, LocalDate cutoff) {
    var result = new LinkedHashMap<Key, Series>();
    db.query(
      sql,
      r -> {
        var key = new Key(r.getString("warehouse"), r.getString("sku"));
        if (!result.containsKey(key)) {
          var supply = new Supply(
            r.getLong("sellable"),
            r.getLong("blocked"),
            r.getLong("reserved"),
            r.getLong("isolated"),
            r.getLong("waiting"),
            r.getLong("inbound")
          );
          result.put(
            key,
            new Series(
              r.getObject("since", LocalDate.class),
              r.getBoolean("retired"),
              supply,
              new ArrayList<>()
            )
          );
        }
        result
          .get(key)
          .days()
          .add(
            new Day(
              r.getObject("day", LocalDate.class),
              r.getLong("shipped"),
              r.getLong("returned"),
              r.getLong("holds"),
              r.getLong("shortages"),
              r.getLong("stock")
            )
          );
      },
      start,
      cutoff
    );
    return result;
  }

  // Outcomes remain separate from the inputs used for the decision.
  Map<Key, Long> shipments(LocalDate start, LocalDate end) {
    var result = new HashMap<Key, Long>();
    db.query(
      """
      SELECT warehouse,sku,sum(-reserved) AS units FROM logistics_event
      WHERE action='SHIP' AND business_date BETWEEN ? AND ?
      AND occurred_at < ((?::date+1)::timestamp AT TIME ZONE 'Asia/Tokyo')
      GROUP BY warehouse,sku
      """,
      r -> {
        result.put(new Key(r.getString("warehouse"), r.getString("sku")), r.getLong("units"));
      },
      start,
      end,
      end
    );
    return result;
  }

  Map<Key, String> gross(LocalDate start, LocalDate cutoff) {
    var result = new HashMap<Key, String>();
    db.query(
      """
      SELECT e.warehouse,e.sku,sum(CASE
      WHEN j.credit IN ('SALES','COST') THEN j.amount
      WHEN j.debit IN ('SALES','COST') THEN -j.amount ELSE 0 END)::text AS gross
      FROM journal j JOIN logistics_event e ON e.id=j.event_id
      WHERE j.business_date BETWEEN ? AND ? AND j.business_date=e.business_date
      AND e.occurred_at < ((?::date+1)::timestamp AT TIME ZONE 'Asia/Tokyo')
      GROUP BY e.warehouse,e.sku
      """,
      r -> {
        result.put(new Key(r.getString("warehouse"), r.getString("sku")), r.getString("gross"));
      },
      start,
      cutoff,
      cutoff
    );
    return result;
  }
}
