package lab.flow.architecture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.Set;
import java.util.spi.ToolProvider;
import java.util.stream.Collectors;
import lab.flow.FlowApplication;
import org.junit.jupiter.api.Test;

class PlanningBoundaryTest {

  private static final String TOTALS = "lab.flow.inventory.ShipmentTotals";

  @Test
  void planningOnlyUsesTheShipmentQueryAndItsResult() throws Exception {
    var classes = Path.of(
      FlowApplication.class.getProtectionDomain().getCodeSource().getLocation().toURI()
    );
    var output = new StringWriter();
    var writer = new PrintWriter(output);
    var status = ToolProvider.findFirst("jdeps")
      .orElseThrow()
      .run(
        writer,
        writer,
        "-verbose:class",
        "-filter:none",
        "-include",
        "lab[.]flow[.]planning[.].+",
        classes.toString()
      );
    assertThat(status).as(output.toString()).isZero();
    checkBoundary(output.toString());
  }

  @Test
  void distinguishesInternalClassesFromTheQuery() {
    var edges = """
    lab.flow.planning.PlanningHistory -> lab.flow.inventory.ShipmentTotals classes
      lab.flow.planning.PlanningHistory -> lab.flow.inventory.ShipmentTotals$Total classes
    lab.flow.planning.Other -> lab.flow.inventory.LogisticsService classes
    lab.flow.planning.Other -> java.util.List java.base
    """;
    assertThatThrownBy(() -> checkBoundary(edges))
      .isInstanceOf(AssertionError.class)
      .hasMessageContaining("lab.flow.inventory.LogisticsService");
  }

  private static void checkBoundary(String output) {
    assertThat(inventoryDependencies(output)).containsExactlyInAnyOrder(TOTALS, TOTALS + "$Total");
  }

  private static Set<String> inventoryDependencies(String output) {
    return output
      .lines()
      .map(line -> line.strip().split("\\s+"))
      .filter(
        parts ->
          parts.length >= 3 && parts[0].startsWith("lab.flow.planning.") && parts[1].equals("->")
      )
      .map(parts -> parts[2])
      .filter(name -> name.startsWith("lab.flow.inventory."))
      .collect(Collectors.toSet());
  }
}
