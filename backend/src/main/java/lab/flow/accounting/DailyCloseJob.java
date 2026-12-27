package lab.flow.accounting;

import java.time.LocalDate;
import java.util.UUID;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.support.TaskExecutorJobOperator;
import org.springframework.batch.core.repository.support.ResourcelessJobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;

@Component
class DailyCloseJob {

  private final JdbcTemplate db;
  private final PlatformTransactionManager tx;

  DailyCloseJob(JdbcTemplate db, PlatformTransactionManager tx) {
    this.db = db;
    this.tx = tx;
  }

  void run(LocalDate end) throws Exception {
    var repository = new ResourcelessJobRepository();
    var operator = new TaskExecutorJobOperator();
    operator.setJobRegistry(
      new org.springframework.batch.core.configuration.support.MapJobRegistry()
    );
    operator.setJobRepository(repository);
    operator.afterPropertiesSet();
    var step = new StepBuilder("dailyBalances", repository)
      .tasklet((contribution, context) -> aggregateNext(end), tx)
      .build();
    var job = new JobBuilder("monthlyClose", repository).start(step).build();
    var params = new JobParametersBuilder()
      .addString("periodEnd", end.toString())
      .addString("attempt", UUID.randomUUID().toString())
      .toJobParameters();
    var execution = operator.start(job, params);
    if (execution.getStatus() != BatchStatus.COMPLETED) throw new IllegalStateException(
      "Daily close interrupted"
    );
  }

  // The tasklet transaction commits both the progress row and all account lines.
  private RepeatStatus aggregateNext(LocalDate end) {
    db.queryForObject(
      "SELECT period_end FROM close_run WHERE period_end=? FOR UPDATE",
      LocalDate.class,
      end
    );
    LocalDate day = db.queryForObject(
      """
      SELECT min(d::date) FROM generate_series(?::timestamp,?::timestamp,interval '1 day') d
      WHERE NOT EXISTS(SELECT 1 FROM close_day c WHERE c.period_end=? AND c.day=d::date)
      """,
      LocalDate.class,
      end.withDayOfMonth(1),
      end,
      end
    );
    if (day == null) return RepeatStatus.FINISHED;
    db.update(
      """
      INSERT INTO close_day(period_end,day,entries,turnover)
      SELECT ?,?,count(*),coalesce(sum(amount),0) FROM close_input WHERE period_end=? AND business_date=?
      """,
      end,
      day,
      end,
      day
    );
    db.update(
      """
      INSERT INTO close_line(period_end,day,account,debit,credit)
      SELECT ?,?,a.code,coalesce(sum(i.amount) FILTER (WHERE i.debit=a.code),0),
      coalesce(sum(i.amount) FILTER (WHERE i.credit=a.code),0)
      FROM close_account a LEFT JOIN close_input i ON i.period_end=a.period_end AND i.business_date=? AND a.code IN(i.debit,i.credit)
      WHERE a.period_end=?
      GROUP BY a.code
      """,
      end,
      day,
      day,
      end
    );
    return RepeatStatus.CONTINUABLE;
  }
}
