package lab.flow.calendar;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.*;
import org.junit.jupiter.api.Test;

class BusinessCalendarTest {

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
