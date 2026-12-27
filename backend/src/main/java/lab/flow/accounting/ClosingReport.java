package lab.flow.accounting;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class ClosingReport {

  private final JdbcTemplate db;

  ClosingReport(JdbcTemplate db) {
    this.db = db;
  }

  List<Map<String, Object>> problems(LocalDate end) {
    return db.queryForList(
      "SELECT reason,reference FROM close_problems WHERE period_end=? ORDER BY reason,reference",
      end
    );
  }

  Map<String, Object> values(LocalDate end) {
    return Map.of(
      "days",
      db.queryForList(
        "SELECT day,entries,turnover::text FROM close_day WHERE period_end=? ORDER BY day",
        end
      ),
      "trial",
      db.queryForList(
        """
        SELECT t.code,a.name,t.carry::text,t.debit::text,t.credit::text,t.balance::text
        FROM close_trial t JOIN close_account a USING(period_end,code) WHERE period_end=? ORDER BY t.code
        """,
        end
      ),
      "openItems",
      db.queryForList(
        """
        SELECT document,partner,sku,receivable::text,payable::text,refund::text
        FROM close_items WHERE period_end=? AND (receivable<>0 OR payable<>0 OR refund<>0) ORDER BY document
        """,
        end
      ),
      "stock",
      db.queryForList(
        """
        SELECT sku,serial,quantity::text,valuation::text FROM close_inventory
        WHERE period_end=? ORDER BY sku,serial
        """,
        end
      ),
      "problems",
      problems(end)
    );
  }

  // Fixed column order. No free text or user-supplied spreadsheet formulas.
  byte[] csv(LocalDate end) {
    StringBuilder file = new StringBuilder(
      "\ufeff区分,対象日,科目,件数,期首残高,借方,貸方,月末残高\r\n"
    );
    db.query(
      "SELECT day,entries,turnover FROM close_day WHERE period_end=? ORDER BY day",
      r -> {
        file
          .append("日次,")
          .append(r.getString(1))
          .append(",,")
          .append(r.getLong(2))
          .append(",,")
          .append(r.getString(3))
          .append(',')
          .append(r.getString(3))
          .append(",\r\n");
      },
      end
    );
    db.query(
      "SELECT code,carry,debit,credit,balance FROM close_trial WHERE period_end=? ORDER BY code",
      r -> {
        String code = r.getString(1);
        if (!code.matches("[A-Z_]+")) throw new IllegalStateException("Invalid account code");
        file
          .append("月次,")
          .append(end)
          .append(',')
          .append(code)
          .append(",,")
          .append(r.getString(2))
          .append(',')
          .append(r.getString(3))
          .append(',')
          .append(r.getString(4))
          .append(',')
          .append(r.getString(5))
          .append("\r\n");
      },
      end
    );
    return file.toString().getBytes(StandardCharsets.UTF_8);
  }
}
