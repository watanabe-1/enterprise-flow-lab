package lab.flow.planning;

import java.math.BigDecimal;
import java.math.RoundingMode;

// Keep the fraction intact until the requested display or order unit is known.
record MovingAverage(long total, int days) {
  MovingAverage {
    if (total < 0 || days < 1) throw new IllegalArgumentException();
  }

  private BigDecimal forDays(int horizon, int scale, RoundingMode rounding) {
    if (horizon < 0) throw new IllegalArgumentException();
    return BigDecimal.valueOf(total)
      .multiply(BigDecimal.valueOf(horizon))
      .divide(BigDecimal.valueOf(days), scale, rounding);
  }

  String daily() {
    return forDays(1, 2, RoundingMode.HALF_UP).toPlainString();
  }

  long units(int horizon) {
    return forDays(horizon, 0, RoundingMode.CEILING).longValueExact();
  }
}
