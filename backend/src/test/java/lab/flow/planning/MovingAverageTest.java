package lab.flow.planning;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;

class MovingAverageTest {

  @Test
  void roundsOnlyAfterScaling() {
    var estimate = new MovingAverage(6, 28);
    assertThat(estimate.daily()).isEqualTo("0.21");
    assertThat(estimate.units(14)).isEqualTo(3);
    assertThat(estimate.units(7)).isEqualTo(2);
    assertThat(estimate.units(0)).isZero();
    assertThat(new MovingAverage(1, 28).units(28)).isOne();
    assertThat(new MovingAverage(0, 28).units(28)).isZero();
    assertThat(new MovingAverage(Long.MAX_VALUE, 28).units(28)).isEqualTo(Long.MAX_VALUE);
    assertThatThrownBy(() -> new MovingAverage(1, 0)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> estimate.units(-1)).isInstanceOf(IllegalArgumentException.class);
  }
}
