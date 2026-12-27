import { project } from "./quality-project.mjs";
import { execFileSync } from "node:child_process";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { randomBytes } from "node:crypto";
import assert from "node:assert/strict";

if (process.env.COMPOSE_PROJECT_NAME !== project) throw Error("Use the isolated quality project");
const name = "phase5_run_" + randomBytes(8).toString("hex");
const folder = resolve("experiments/shipments");
function compose(...args) {
  execFileSync("docker", ["compose", ...args], { stdio: "inherit" });
}
function sql(input) {
  return execFileSync(
    "docker",
    [
      "compose",
      "exec",
      "-T",
      "db",
      "psql",
      "-X",
      "-U",
      "flow",
      "-d",
      name,
      "-v",
      "ON_ERROR_STOP=1",
      "-At",
    ],
    { encoding: "utf8", input },
  ).trim();
}
function snapshot() {
  const tables = [
    "logistics_doc",
    "logistics_event",
    "inventory_balance",
    "accounting_period",
    "settlement",
    "journal",
    "close_input",
    "close_run",
    "close_attempt",
    "close_day",
    "close_line",
  ];
  return sql(
    tables
      .map((t) => "SELECT '" + t + "',to_jsonb(r)::text FROM " + t + " r ORDER BY 2;")
      .join("\n"),
  );
}
console.log("Shipment exercise database and topic", name);
// The fixture needs PostgreSQL and Keycloak only. Let Kafka start in the meantime.
compose("up", "--build", "-d", "broker");
compose("exec", "-T", "db", "createdb", "-U", "flow", name);
compose(
  "run",
  "--rm",
  "--no-deps",
  "-e",
  "SPRING_DATASOURCE_URL=jdbc:postgresql://db:5432/" + name,
  "-e",
  "STREAM_FIXTURE=true",
  "backend",
  "mvn",
  "-B",
  "-ntp",
  "-Dtest=StreamFixtureTest",
  "test",
);
if (process.env.EFL_STOP_AFTER_FIXTURE === "true") {
  compose("stop", "frontend", "backend", "keycloak");
}
compose("up", "-d", "--no-recreate", "--wait", "--wait-timeout", "180", "broker");
sql(readFileSync(folder + "/history.sql", "utf8"));
const original = snapshot();
compose(
  "run",
  "--rm",
  "--no-deps",
  "-v",
  folder + ":/lab:ro",
  "-w",
  "/tmp",
  "-e",
  "STREAM_DB=" + name,
  "backend",
  "sh",
  "-ec",
  'cd "$(mktemp -d)" && cp -R /lab/pom.xml /lab/src /lab/run.sh . && sh run.sh',
);
assert.deepEqual(snapshot(), original);
const results = sql(`
  SELECT closed_through FROM accounting_period;
  SELECT count(*) FROM close_problems;
  SELECT count(*) FROM comparison_result WHERE expected=observed AND cardinality(missing)=0;
`);
assert.deepEqual(results.split(/\r?\n/), ["2024-02-29", "0", "2"]);
const checks = ["inventory", "accounting", "closing"].map(
  (test) => `\\echo ${test}\n` + readFileSync("scripts/" + test + "-check.sql", "utf8"),
);
assert.deepEqual(sql(checks.join("\n")).split(/\r?\n/), ["inventory", "accounting", "closing"]);
console.log("Verified shipment totals, quarantine, replay and unchanged closed period in " + name);
