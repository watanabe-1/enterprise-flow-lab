package lab;

import java.nio.file.*;
import java.util.*;
import org.apache.beam.runners.flink.*;
import org.apache.beam.sdk.*;
import org.apache.beam.sdk.io.TextIO;
import org.apache.beam.sdk.options.PipelineOptionsFactory;
import org.apache.beam.sdk.transforms.*;
import org.apache.beam.sdk.values.*;

final class Totals {

  static class SumDay extends DoFn<KV<String, Iterable<Long>>, String> {

    @ProcessElement
    public void total(@Element KV<String, Iterable<Long>> day, OutputReceiver<String> out) {
      long count = 0,
        units = 0;
      for (long q : day.getValue()) {
        count++;
        units = Math.addExact(units, q);
      }
      out.output(day.getKey() + "|" + count + "|" + units);
    }
  }

  // Both channels have already been checked against the source, so equal deliveries are byte-identical.
  private static void aggregate(PCollection<String> messages, String label, Path output) {
    messages
      .apply(label + " distinct", Distinct.create())
      .apply(
        label + " business day",
        MapElements.into(
          TypeDescriptors.kvs(TypeDescriptors.strings(), TypeDescriptors.longs())
        ).via((String line) -> {
          String[] f = line.split("[|]");
          return KV.of(f[2] + "|" + f[3] + "|" + f[4], Long.parseLong(f[5]));
        })
      )
      .apply(label + " group", GroupByKey.create())
      .apply(label + " sum", ParDo.of(new SumDay()))
      .apply(label + " write", TextIO.write().to(output.toString()).withoutSharding());
  }

  static List<String> compare(
    Path file,
    List<String> events,
    List<String> expected
  ) throws Exception {
    var options = PipelineOptionsFactory.as(FlinkPipelineOptions.class);
    options.setRunner(FlinkRunner.class);
    options.setFlinkMaster("[local]");
    options.setParallelism(1);
    options.setStreaming(true);
    var p = Pipeline.create(options);
    Path folder = Files.createTempDirectory("shipment-");
    Path batch = folder.resolve("file");
    Path live = folder.resolve("events");
    aggregate(p.apply("Read file", TextIO.read().from(file.toString())), "File", batch);
    aggregate(p.apply("Read Kafka snapshot", Create.of(events)), "Event", live);
    var state = p.run().waitUntilFinish();
    if (state != PipelineResult.State.DONE) throw new IllegalStateException("Pipeline " + state);
    var rows = Files.readAllLines(batch).stream().sorted().toList();
    if (!rows.equals(expected)) throw new IllegalStateException(
      "File totals " + rows + " expected " + expected
    );
    return Files.readAllLines(live).stream().sorted().toList();
  }
}
