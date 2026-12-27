package lab.flow.calendar;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.*;
import org.junit.jupiter.api.Test;

class BusinessCalendarTest {

  @Test
  void lastRegisteredDayRemainsOpenWhenTheNextBusinessDayIsUnknown() {
    var day = LocalDate.of(2099, 12, 31);
    var cutoff = day.atTime(17, 0);
    assertThat(BusinessCalendar.plan(cutoff.minusSeconds(1))).isEqualTo(
      new BusinessCalendar.Plan(day, 2, "OPEN", day)
    );
    var afterCutoff = new BusinessCalendar.Plan(day, 2, "OPEN", null);
    assertThat(BusinessCalendar.plan(cutoff)).isEqualTo(afterCutoff);
    assertThat(BusinessCalendar.plan(cutoff.plusSeconds(1))).isEqualTo(afterCutoff);
  }

  @Test
  void unregisteredDayHasNoSchedule() {
    for (var day : new LocalDate[] { LocalDate.of(1969, 12, 31), LocalDate.of(2100, 1, 1) }) {
      var plan = BusinessCalendar.plan(day.atStartOfDay());
      assertThat(plan.confirmedDay()).isEqualTo(day);
      assertThat(plan.status()).isEqualTo("MISSING");
      assertThat(plan.earliest()).isNull();
    }
  }

  @Test
  void closedDayKeepsItsConfirmationDateAndHasANextBusinessDay() {
    var saturday = LocalDate.of(2026, 4, 4);
    assertThat(BusinessCalendar.plan(saturday.atTime(10, 0))).isEqualTo(
      new BusinessCalendar.Plan(saturday, 2, "CLOSED", LocalDate.of(2026, 4, 6))
    );
  }

  @Test
  void cutoffAndReplay() {
    var day = LocalDate.of(2026, 4, 3);
    assertThat(BusinessCalendar.plan(day.atTime(16, 59, 59)).earliest()).isEqualTo(day);
    for (int minute : new int[] { 0, 1 })
      assertThat(BusinessCalendar.plan(day.atTime(17, minute)).earliest()).isEqualTo("2026-04-06");
    var initial = BusinessCalendar.plan(LocalDateTime.parse("2025-12-31T23:59"));
    assertThat(initial.earliest()).isEqualTo("2026-01-02");
    assertThat(BusinessCalendar.plan(LocalDateTime.parse("2026-01-01T00:00")).earliest()).isEqualTo(
      "2026-01-05"
    );
    assertThat(BusinessCalendar.plan(LocalDateTime.parse("2025-12-31T23:59"))).isEqualTo(initial);
    assertThat(BusinessCalendar.plan(day.plusDays(1).atStartOfDay()).status()).isEqualTo("CLOSED");
    assertThat(BusinessCalendar.plan(LocalDate.of(2100, 1, 1).atStartOfDay()).status()).isEqualTo(
      "MISSING"
    );
    assertThat(BusinessCalendar.payment(YearMonth.of(2024, 2))).isEqualTo("2024-04-01");
  }
}
