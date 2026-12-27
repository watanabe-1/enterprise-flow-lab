import assert from "node:assert/strict";
import childProcess from "node:child_process";
import { syncBuiltinESMExports } from "node:module";
import test from "node:test";

// Exercise the CLI in this test process without launching Bun or Docker.
async function invoke(t, ...args) {
  const argv = process.argv;
  const env = process.env;
  const calls = [];
  const log = t.mock.method(console, "log", () => {});
  const exec = t.mock.method(childProcess, "execFileSync", (program, params) => {
    calls.push([program, ...params]);
  });
  syncBuiltinESMExports();
  try {
    process.env = { ...env };
    process.argv = [...argv.slice(0, 2), "unit", ...args];
    await import(`./verify.mjs?case=${args.join("-")}`);
    return calls;
  } finally {
    process.argv = argv;
    process.env = env;
    log.mock.restore();
    exec.mock.restore();
    syncBuiltinESMExports();
  }
}

test("unit runs all suites in order and supports each independently", async (t) => {
  const catalog = await invoke(t, "catalog");
  assert.deepEqual(catalog, [
    ["bun", "install", "--frozen-lockfile"],
    ["bun", "test", "--coverage", "tests/catalog.test.jsx"],
  ]);
  const planning = await invoke(t, "planning");
  assert.deepEqual(
    planning.filter(([program]) => program !== "node"),
    [
      [
        "docker",
        "compose",
        "run",
        "--rm",
        "--no-deps",
        "-T",
        "backend",
        "mvn",
        "-B",
        "-ntp",
        "-Dtest=MovingAverageTest,PlanningBoundaryTest",
        "test",
      ],
    ],
  );
  const calendar = await invoke(t, "calendar");
  assert.deepEqual(calendar[1], ["bun", "test", "--coverage", "tests/schedule.test.jsx"]);
  assert.ok(calendar.at(-1).includes("-Dtest=BusinessCalendarTest"));
  const all = await invoke(t);
  assert.deepEqual(all[1], [...catalog[1], "tests/schedule.test.jsx"]);
  assert.ok(
    all.at(-1).includes("-Dtest=MovingAverageTest,PlanningBoundaryTest,BusinessCalendarTest"),
  );
});

test("unit rejects unknown and extra arguments", async (t) => {
  await assert.rejects(invoke(t, "inventory"), /Expected unit/);
  await assert.rejects(invoke(t, "catalog", "planning"), /Expected unit/);
});
