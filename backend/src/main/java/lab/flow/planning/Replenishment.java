package lab.flow.planning;

import java.math.*;
import java.util.List;
import lab.flow.planning.PlanningHistory.*;

record Replenishment(
  Supply supply,
  List<Day> days,
  long shipped,
  long returned,
  long holds,
  long shortages,
  String averageStock,
  String turns,
  long position,
  String status,
  Forecast forecast
) {
  static final int WINDOW = 28;

  record Forecast(
    String daily,
    long buffer,
    long point,
    long target,
    long proposal,
    long predicted
  ) {}

  record Policy(int lead, int safety, int review) {}

  static Replenishment calculate(Series input, Policy policy) {
    var days = input.days();
    long shipped = days.stream().mapToLong(Day::shipped).sum();
    long stock = days.stream().mapToLong(Day::stock).sum();
    long position = Math.addExact(input.supply().sellable(), input.supply().inbound());
    boolean observed = !input.since().isAfter(days.getFirst().day());
    String turns =
      observed && stock > 0
        ? BigDecimal.valueOf(shipped)
            .multiply(BigDecimal.valueOf(WINDOW))
            .divide(BigDecimal.valueOf(stock), 2, RoundingMode.HALF_UP)
            .toPlainString()
        : null;
    String average = observed ? new MovingAverage(stock, WINDOW).daily() : null;
    Forecast forecast = null;
    String status;
    if (input.retired()) status = "RETIRED";
    else if (!observed) status = "SHORT_HISTORY";
    else {
      var rate = new MovingAverage(shipped, WINDOW);
      long buffer = rate.units(policy.safety());
      long point = rate.units(policy.lead()) + buffer;
      long target = rate.units(policy.lead() + policy.review()) + buffer;
      long proposal = position <= point ? target - position : 0;
      forecast = new Forecast(
        rate.daily(),
        buffer,
        point,
        target,
        proposal,
        rate.units(policy.review())
      );
      status = shipped == 0 ? "NO_SHIPMENTS" : proposal > 0 ? "ORDER" : "KEEP";
    }
    return new Replenishment(
      input.supply(),
      days,
      shipped,
      days.stream().mapToLong(Day::returned).sum(),
      days.stream().mapToLong(Day::holds).sum(),
      days.stream().mapToLong(Day::shortages).sum(),
      average,
      turns,
      position,
      status,
      forecast
    );
  }
}
