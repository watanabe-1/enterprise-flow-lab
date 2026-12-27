import { execFileSync } from "node:child_process";
import { readFileSync } from "node:fs";
import assert from "node:assert/strict";

const docker = (...args) =>
  execFileSync("docker", args, { encoding: "utf8", timeout: 120000 }).trim();
const queryPath = "backend/src/main/resources/inventory/shipments.sql";
let position = 0;
const query = readFileSync(queryPath, "utf8").replaceAll("?", () => "$" + ++position);
assert.equal(position, 3);
const prepared = "PREPARE totals(date,date,date) AS " + query + ";";
const execute = "EXECUTE totals('2024-04-01','2024-04-01','2024-04-01')";
const runner = ["--cpus=1", "--memory=512m"];
const load =
  "grafana/k6:1.6.1@sha256:a5ad6bc089a08d77c3ec49f3db8c6fa7a148e4073efcac44c675dbaf3568d8e1";
const local = (file) => process.cwd().replaceAll("\\", "/") + "/" + file + ":/";

function measure(size) {
  const db = docker(
    "run",
    "--pull=never",
    "-d",
    "--network=none",
    "--cpus=2",
    "--memory=1g",
    "-e",
    "POSTGRES_HOST_AUTH_METHOD=trust",
    "efl-quality-postgres:17.12-local",
    "-c",
    "listen_addresses=127.0.0.1",
  );
  console.log({ size, db });
  const exec = (...args) => docker("exec", db, ...args);
  const sql = (statement, database = "postgres") =>
    exec(
      "psql",
      "-XqAt",
      "-v",
      "ON_ERROR_STOP=1",
      "-U",
      "postgres",
      "-d",
      database,
      "-c",
      statement,
    );
  const network = "--network=container:" + db;
  let api;
  try {
    exec("sh", "-ec", "until pg_isready -h 127.0.0.1 -U postgres; do sleep 1; done");
    sql(`CREATE TABLE logistics_event AS
      SELECT i AS id, CASE WHEN i%5=0 THEN 'SHIP' ELSE 'RESERVE' END AS action,
        date '2024-04-01'+i%100 AS business_date,
        timestamptz '2024-04-01 12:00+09'+(i%100)*interval '1 day' AS occurred_at,
        CASE WHEN i%200=0 THEN 'E01' ELSE 'W01' END AS warehouse,
        'LAB'::text AS sku, CASE WHEN i%5=0 THEN -2 ELSE 1 END::bigint AS reserved
      FROM generate_series(1,${size}) i; ANALYZE logistics_event`);
    api = docker(
      "run",
      "--pull=never",
      "-d",
      network,
      ...runner,
      "-v",
      "efl-quality_maven-user:/cache:ro",
      "-v",
      local(queryPath) + "shipments.sql:ro",
      "-v",
      local("experiments/performance/Probe.java") + "Probe.java:ro",
      "efl-quality-backend",
      "sh",
      "-ec",
      'jar=/cache/repository/org/postgresql/postgresql/42.7.15/postgresql-42.7.15.jar; test -f "$jar"; echo "$jar"; exec java -Xmx128m -cp "$jar" /Probe.java',
    );
    console.log({ api });
    docker(
      "exec",
      api,
      "sh",
      "-ec",
      "for i in $(seq 30); do curl -fs http://127.0.0.1:9090/ && exit 0; sleep 1; done; exit 1",
    );
    console.log(docker("logs", api));
    const units = size / 100;
    const expected = "{E01/LAB=" + units + ", W01/LAB=" + units + "}";
    const totals = (database) =>
      sql(prepared + execute, database)
        .split(/\r?\n/)
        .sort();
    const check = (database) =>
      assert.deepEqual(totals(database), ["E01|LAB|" + units, "W01|LAB|" + units]);
    function stats(id) {
      const [cpu, memory] = docker(
        "exec",
        id,
        "sh",
        "-ec",
        "head -1 /sys/fs/cgroup/cpu.stat; cat /sys/fs/cgroup/memory.current",
      ).split(/\r?\n/);
      assert.match(cpu, /^usage_usec +\d+$/);
      assert.match(memory, /^[1-9]\d*$/);
      return { cpu: Number(cpu.trim().split(/ +/)[1]) / 1000, memoryMiB: Number(memory) / 1048576 };
    }
    for (const indexed of [false, true]) {
      if (indexed)
        sql("CREATE INDEX ship_day ON logistics_event(business_date) WHERE action='SHIP'");
      check();
      console.log(sql(prepared + "EXPLAIN (ANALYZE, BUFFERS) " + execute));
      const before = [db, api].map(stats);
      const report = JSON.parse(
        docker(
          "run",
          "--rm",
          network,
          ...runner,
          "-e",
          "EXPECTED=" + expected,
          "-v",
          local("experiments/performance/load.js") + "load.js:ro",
          load,
          "run",
          "--no-usage-report",
          "--quiet",
          "/load.js",
        ),
      );
      assert.equal(report.requests, 40);
      assert.equal(report.passed, 40);
      assert.ok(Number.isFinite(report.p95) && report.p95 > 0);
      const resources = [db, api].map((id, i) => {
        const { cpu, memoryMiB } = stats(id);
        return { cpuMs: cpu - before[i].cpu, memoryMiB };
      });
      console.log({ indexed, report, resources });
    }
    const digest = (database) =>
      exec(
        "sh",
        "-ec",
        `set -o pipefail; psql -XqAt -U postgres -d ${database} -c 'COPY (SELECT * FROM logistics_event ORDER BY id) TO STDOUT' | sha256sum`,
      );
    const original = digest("postgres");
    exec("pg_dump", "-U", "postgres", "-Fc", "-f", "/tmp/history.dump", "postgres");
    const start = performance.now();
    exec("createdb", "-U", "postgres", "restored");
    exec("pg_restore", "-U", "postgres", "-e", "-d", "restored", "/tmp/history.dump");
    const restoredMs = performance.now() - start;
    assert.equal(digest("restored"), original);
    check("restored");
    console.log({ restoredMs, verifiedMs: performance.now() - start, original });
  } finally {
    try {
      if (api) docker("stop", api);
    } finally {
      docker("stop", db);
    }
  }
}

for (const size of [10000, 100000, 1000000]) measure(size);
