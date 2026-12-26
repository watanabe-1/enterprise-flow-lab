package lab.flow.calendar;

import java.time.*;

// Immutable exercise calendars. A revision applies only to new requests.
public final class BusinessCalendar {

  private BusinessCalendar() {}

  public static final ZoneId TOKYO = ZoneId.of("Asia/Tokyo");

  public record Plan(LocalDate confirmedDay, int revision, String status, LocalDate earliest) {}

  private static boolean registered(LocalDate day) {
    return day.getYear() >= 1970 && day.getYear() <= 2099;
  }

  public static boolean open(LocalDate day, int revision) {
    return (
      registered(day) &&
      day.getDayOfWeek().getValue() <= 5 &&
      !(day.getMonthValue() == 1 && day.getDayOfMonth() <= revision)
    );
  }

  private static LocalDate next(LocalDate day, int revision) {
    while (registered(day) && !open(day, revision)) day = day.plusDays(1);
    return registered(day) ? day : null;
  }

  public static Plan plan(LocalDateTime time) {
    var day = time.toLocalDate();
    int revision = day.getYear() < 2026 ? 1 : 2;
    if (!registered(day)) return new Plan(day, revision, "MISSING", null);
    var earliest = next(time.getHour() >= 17 ? day.plusDays(1) : day, revision);
    return new Plan(day, revision, open(day, revision) ? "OPEN" : "CLOSED", earliest);
  }

  public static LocalDate payment(YearMonth month) {
    return next(month.plusMonths(1).atEndOfMonth(), 3);
  }
}
