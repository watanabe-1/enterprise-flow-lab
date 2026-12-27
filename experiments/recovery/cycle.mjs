import assert from "node:assert/strict";
import { execFile, execFileSync } from "node:child_process";
import { readFileSync } from "node:fs";
import { setTimeout as delay } from "node:timers/promises";
import { promisify } from "node:util";
import { project } from "../../scripts/quality-project.mjs";
import { checkArchive, checksum, checkSnapshot, checkTime } from "./check.mjs";

const query =
  "SELECT sum(consolidated),min(consolidated) FILTER(WHERE code='SALES'),sum(adjustment) FROM consolidated_trial;";
const readers = 4,
  samples = 20;
const docker = (args, input) =>
  execFileSync("docker", args, {
    input,
    stdio: ["pipe", "pipe", "pipe"],
    timeout: 90000,
    maxBuffer: 32 * 1024 * 1024,
  });
const run = promisify(execFile);

export function measure(result) {
  const ms = [];
  assert.equal(result.length, readers);
  for (const output of result) {
    const lines = output.trim().split(/\r?\n/);
    assert.equal(lines.length, samples * 2);
    for (let i = 0; i < lines.length; i += 2) {
      assert.equal(lines[i], "0|-4000|0");
      const match = /^Time: ([\d.]+) ms/.exec(lines[i + 1]);
      assert.ok(match);
      ms.push(Number(match[1]));
    }
  }
  ms.sort((a, b) => a - b);
  const p95 = ms[Math.ceil(ms.length * 0.95) - 1];
  assert.ok(ms.every((v) => Number.isFinite(v) && v >= 0) && p95 <= 1000, "照会p95が1秒を超過");
  return { requests: ms.length, p95 };
}

function execArgs(container, db) {
  return [
    "exec",
    "-i",
    "-e",
    "LC_ALL=C",
    container,
    "psql",
    "-XqAt",
    "-v",
    "ON_ERROR_STOP=1",
    "-v",
    "replay_key=",
    "-U",
    "flow",
    "-d",
    db,
  ];
}
function sql(container, db, statement) {
  return docker(execArgs(container, db), statement + "\n")
    .toString()
    .trim();
}
function connections(container, name, enabled) {
  docker(
    [...execArgs(container, "postgres"), "-v", "target=" + name],
    enabled
      ? 'ALTER DATABASE :"target" ALLOW_CONNECTIONS true;\n'
      : 'ALTER DATABASE :"target" ALLOW_CONNECTIONS false;\n',
  );
}
function snapshot(container, db) {
  const rows = {},
    sequences = {};
  const system = sql(container, db, "SELECT system_identifier FROM pg_control_system()");
  const lines = sql(
    container,
    db,
    readFileSync(new URL("./snapshot.sql", import.meta.url), "utf8"),
  );
  for (const line of lines.split(/\r?\n/)) {
    const [kind, name, value] = line.split("|");
    assert.ok(["sequence", "rows"].includes(kind) && name && value);
    (kind === "sequence" ? sequences : rows)[name] = value;
  }
  for (const table of [
    "close_account",
    "subcontract_issue",
    "subcontract_receipt",
    "fixed_asset",
    "monthly_budget",
    "subsidiary_return",
  ])
    assert.match(rows[table], /^[a-f0-9]{64}$/);
  assert.ok(Object.keys(sequences).length);
  return { system, rows, sequences };
}
function audit(container, db) {
  for (const area of ["accounting", "inventory", "closing"]) {
    assert.equal(
      sql(container, db, readFileSync("scripts/" + area + "-check.sql", "utf8")),
      "",
      area,
    );
  }
  assert.equal(sql(container, db, "SELECT count(*) FROM close_problems"), "0");
  assert.equal(sql(container, db, query), "0|-4000|0");
}
async function loadTrial(container, db) {
  const commands = ["\\timing on", ...Array(samples).fill(query)].join("\n") + "\n";
  const output = await Promise.all(
    Array.from({ length: readers }, async () => {
      const task = run("docker", execArgs(container, db), { timeout: 60000 });
      task.child.stdin.end(commands);
      return (await task).stdout;
    }),
  );
  return measure(output);
}

export async function verifyRecovery(name) {
  assert.equal(process.env.COMPOSE_PROJECT_NAME, project);
  assert.match(name, /^cycle_run_[0-9a-f]{16}$/);
  const primary = docker(["compose", "ps", "-q", "db"]).toString().trim();
  assert.match(primary, /^[a-f0-9]{12,64}$/);
  const standby = name.replaceAll("_", "-") + "-standby";
  const before = await loadTrial(primary, name);
  audit(primary, name);
  const expected = snapshot(primary, name);
  const cut = performance.now();
  const archive = docker(["exec", primary, "pg_dump", "-U", "flow", "-Fc", "-d", name]);
  const digest = checksum(archive);
  assert.deepEqual(snapshot(primary, name), expected);
  const start = performance.now();
  const ageMs = start - cut;
  checkTime(ageMs, 0);
  let blocked = false,
    running = false;
  try {
    // Only the new test database is unavailable. The server and other databases stay online.
    blocked = true;
    connections(primary, name, false);
    assert.throws(
      () => sql(primary, name, "SELECT 1"),
      (err) => /not currently accepting connections/.test(err.stderr.toString()),
    );
    const detectionMs = performance.now() - start;
    assert.ok(detectionMs <= 10000, "障害検出が10秒を超過");
    console.log("HOLD: isolated cycle database unavailable", { detectionMs });
    execFileSync(
      "docker",
      [
        "compose",
        "-f",
        "compose.yaml",
        "-f",
        "experiments/recovery/compose.yaml",
        "run",
        "--no-deps",
        "--rm",
        "-d",
        "--name",
        standby,
        "standby",
      ],
      { env: { ...process.env, DR_DATABASE: "db" }, timeout: 60000 },
    );
    running = true;
    for (let i = 0; ; i++) {
      try {
        docker(["exec", standby, "pg_isready", "-h", "127.0.0.1", "-U", "flow", "-d", "flow"]);
        break;
      } catch (error) {
        if (i >= 44) throw error;
        await delay(1000);
      }
    }
    assert.notEqual(
      sql(standby, "flow", "SELECT system_identifier FROM pg_control_system()"),
      expected.system,
    );
    docker(["exec", standby, "createdb", "-U", "flow", name]);
    checkArchive(archive, digest);
    docker(
      [
        "exec",
        "-i",
        standby,
        "pg_restore",
        "--exit-on-error",
        "--single-transaction",
        "-U",
        "flow",
        "-d",
        name,
      ],
      archive,
    );
    const actual = snapshot(standby, name);
    checkSnapshot(expected, actual);
    audit(standby, name);
    execFileSync(
      "docker",
      [
        "compose",
        "run",
        "--rm",
        "--no-deps",
        "-e",
        "SPRING_DATASOURCE_URL=jdbc:postgresql://" + standby + ":5432/" + name,
        "-e",
        "CYCLE_READBACK=true",
        "backend",
        "mvn",
        "-B",
        "-ntp",
        "-Dtest=CycleReadbackTest",
        "test",
      ],
      { stdio: "inherit", timeout: 180000 },
    );
    checkSnapshot(expected, snapshot(standby, name));
    const after = await loadTrial(standby, name);
    const outageMs = performance.now() - start;
    checkTime(ageMs, outageMs);
    console.log(
      "Cycle recovery verified",
      JSON.stringify({
        before,
        after,
        ageMs,
        detectionMs,
        outageMs,
        tablesAndViews: Object.keys(actual.rows).length,
        sequences: Object.keys(actual.sequences).length,
      }),
    );
  } finally {
    try {
      if (blocked) connections(primary, name, true);
    } finally {
      if (running) docker(["stop", standby]);
    }
  }
  assert.deepEqual(snapshot(primary, name), expected);
}
