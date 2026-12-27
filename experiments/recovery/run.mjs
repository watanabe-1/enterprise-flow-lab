import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { randomUUID } from "node:crypto";
import { mkdtempSync, readFileSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { checkArchive, checksum, checkSnapshot, checkTime, missingKeys, limits } from "./check.mjs";

process.chdir(fileURLToPath(new URL("../../", import.meta.url)));
const project = "efl-dr-" + randomUUID();
const folder = mkdtempSync(join(tmpdir(), "efl-dr-"));
const file = (name) => join(folder, name);
const key = randomUUID();
const payment = { key, action: "PAY", document: "GR-LAB2", amount: "1000" };
const env = {
  ...process.env,
  AUTH_ORIGIN: "http://keycloak:8080",
  WEB_ORIGIN: "http://frontend:3000",
  DR_DATABASE: "db",
};
function compose(args, options = {}) {
  return execFileSync(
    "docker",
    [
      "compose",
      "-p",
      project,
      "-f",
      "compose.yaml",
      "-f",
      "experiments/recovery/compose.yaml",
      ...args,
    ],
    { env, timeout: 900000, maxBuffer: 32 * 1024 * 1024, ...options },
  );
}
function up(...services) {
  compose(["up", "-d", "--wait", "--wait-timeout", "900", ...services], { stdio: "inherit" });
}
function command(service, args, input) {
  return compose(["exec", "-T", service, ...args], { input, timeout: 60000 });
}
function sql(service, statement, database = "flow", replayKey = "") {
  return command(
    service,
    [
      "psql",
      "-XqAt",
      "-v",
      "ON_ERROR_STOP=1",
      "-v",
      "replay_key=" + replayKey,
      "-U",
      "flow",
      "-d",
      database,
    ],
    statement + "\n",
  )
    .toString()
    .trim();
}
function browser(phase, request = payment) {
  const response = compose(
    ["run", "--rm", "-T", "--no-deps", "e2e", "node", "browser.mjs", phase],
    { input: JSON.stringify(request), timeout: phase === "prepare" ? 600000 : 90000 },
  );
  const result = JSON.parse(response.toString());
  assert.equal(result.phase, phase);
  console.log("verified", phase);
  return result.payment;
}
function audit(service) {
  for (const name of ["accounting", "inventory", "closing"]) {
    assert.equal(sql(service, readFileSync("scripts/" + name + "-check.sql", "utf8")), "", name);
  }
  assert.equal(sql(service, "SELECT count(*) FROM close_problems"), "0");
  assert.equal(sql(service, "SELECT closed_through FROM accounting_period"), "2024-12-31");
  assert.equal(
    sql(service, "SELECT count(*) FROM annual_opening WHERE period_end='2024-12-31'"),
    "6",
  );
  assert.equal(sql(service, "SELECT available FROM inventory_balance WHERE sku='CLOSE-LAB'"), "4");
}
function snapshot(service, database = "flow", replayKey = "") {
  const query = (s) => sql(service, s, database, replayKey);
  const system = query("SELECT system_identifier FROM pg_control_system()");
  const rows = {},
    sequences = {};
  const values = query(readFileSync("experiments/recovery/snapshot.sql", "utf8"));
  for (const line of values.split(/\r?\n/)) {
    const [kind, name, value] = line.split("|");
    assert.ok(name && value);
    (kind === "sequence" ? sequences : rows)[name] = value;
  }
  assert.ok(Object.keys(sequences).length > 0);
  return { system, rows, sequences };
}
function keys(service) {
  return sql(service, "SELECT actor||'/'||request_key FROM settlement ORDER BY id").split(/\r?\n/);
}
function money(service, bank, payable) {
  assert.equal(
    sql(service, "SELECT balance FROM account_balances WHERE code='BANK'"),
    String(bank),
  );
  assert.equal(
    sql(service, "SELECT outstanding FROM open_items WHERE document='GR-LAB2'"),
    String(payable),
  );
}

const save = (name, data) =>
  writeFileSync(file(name), JSON.stringify(data, null, 2), { flag: "wx", mode: 0o600 });
const load = (name) => JSON.parse(readFileSync(file(name), "utf8"));
function restore(database) {
  const bytes = readFileSync(file("business.dump"));
  checkArchive(bytes, load("cut.json").digest);
  command(
    "standby",
    ["pg_restore", "--exit-on-error", "--single-transaction", "-U", "flow", "-d", database],
    bytes,
  );
}
function run() {
  console.log({ project, folder, limits });
  up("db", "keycloak", "backend", "frontend");
  assert.equal(sql("db", "SELECT count(*) FROM journal"), "0");
  sql(
    "db",
    "BEGIN;\n" + readFileSync("backend/src/test/resources/closing.sql", "utf8") + "\nCOMMIT;",
  );
  browser("prepare");
  audit("db");
  money("db", 2000, 3000);
  const original = snapshot("db");
  const initialKeys = keys("db");
  const cut = performance.now();
  const archive = command("db", ["pg_dump", "-U", "flow", "-Fc", "-d", "flow"]);
  writeFileSync(file("business.dump"), archive, { flag: "wx", mode: 0o600 });
  save("cut.json", { original, digest: checksum(archive), initialKeys });
  const savedCut = load("cut.json");
  assert.deepEqual(savedCut, { original, digest: checksum(archive), initialKeys });
  checkArchive(readFileSync(file("business.dump")), savedCut.digest);
  assert.deepEqual(snapshot("db"), original);
  save("request.json", payment);
  const savedRequest = load("request.json");
  assert.deepEqual(savedRequest, payment);
  const receipt = browser("pay", savedRequest);
  assert.ok(Number.isSafeInteger(receipt.id) && receipt.id > 0);
  assert.deepEqual(receipt, {
    id: receipt.id,
    action: payment.action,
    amount: Number(payment.amount),
    document: payment.document,
    original: null,
  });
  money("db", 1000, 2000);
  const paid = keys("db");
  const expected = ["accounting/" + key];
  missingKeys(paid, initialKeys, expected);
  const paidProof = { receipt, paid, state: snapshot("db", "flow", key) };
  save("source.json", paidProof);
  assert.deepEqual(load("source.json"), paidProof);
  const start = performance.now();
  const ageMs = start - cut;
  const elapsed = () => performance.now() - start;
  checkTime(ageMs, 0);
  compose(["stop", "backend", "db"], { stdio: "inherit" });
  assert.equal(compose(["ps", "--status", "running", "-q", "backend", "db"]).toString().trim(), "");
  up("--no-deps", "standby");
  const proof = load("cut.json");
  const source = load("source.json");
  const request = load("request.json");
  assert.deepEqual(request, payment);
  assert.deepEqual(proof, savedCut);
  assert.deepEqual(source, paidProof);
  assert.notEqual(
    sql("standby", "SELECT system_identifier FROM pg_control_system()"),
    proof.original.system,
  );
  assert.equal(sql("standby", "SELECT count(*) FROM pg_tables WHERE schemaname='public'"), "0");

  // Rehearse a failed gate in an isolated copy before permitting application startup.
  command("standby", ["createdb", "-U", "flow", "quarantine"]);
  restore("quarantine");
  sql("standby", "UPDATE inventory_balance SET available=3 WHERE sku='CLOSE-LAB'", "quarantine");
  const damaged = snapshot("standby", "quarantine");
  assert.throws(() => checkSnapshot(proof.original, damaged), /退避時点との不一致/);
  console.log("HOLD: quarantine");
  restore("flow");
  const restoredMs = elapsed();
  checkSnapshot(proof.original, snapshot("standby"));
  audit("standby");
  money("standby", 2000, 3000);
  const missing = missingKeys(source.paid, keys("standby"), ["accounting/" + request.key]);
  checkTime(ageMs, elapsed());
  env.DR_DATABASE = "standby";
  up("--no-deps", "backend");
  browser("restored");
  checkSnapshot(proof.original, snapshot("standby"));
  const readMs = elapsed();
  checkTime(ageMs, readMs);
  assert.deepEqual(browser("replay", request), source.receipt);
  missingKeys(source.paid, keys("standby"), []);
  audit("standby");
  money("standby", 1000, 2000);
  checkSnapshot(source.state, snapshot("standby", "flow", request.key));
  const outageMs = elapsed();
  checkTime(ageMs, outageMs);
  const result = {
    ageMs,
    restoredMs,
    readMs,
    outageMs,
    missing: missing.length,
    remaining: 0,
    bytes: archive.length,
    objects: Object.keys(original.rows).length,
    sequences: Object.keys(original.sequences).length,
    source: original.system,
    target: damaged.system,
  };
  save("result.json", result);
  console.log("PASS", result);
}
try {
  run();
} catch (error) {
  console.error("HOLD", project, error.message);
  process.exitCode = 1;
} finally {
  compose(["stop"], { stdio: "inherit" });
}
