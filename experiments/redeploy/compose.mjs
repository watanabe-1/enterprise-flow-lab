import { promisify } from "node:util";
import { execFile, execFileSync } from "node:child_process";
import { readFileSync } from "node:fs";
import assert from "node:assert/strict";
import { setTimeout as delay } from "node:timers/promises";
import { reader } from "../../scripts/reader.mjs";
import { verifyState, verifyHttp } from "./check.mjs";

const project = "efl-quality";
assert.equal(process.env.COMPOSE_PROJECT_NAME, project, "検証用Compose名を指定してください");
assert.ok(!process.env.KEYCLOAK_INTERNAL, "認証先の上書きを解除してください");
Object.assign(process.env, {
  API_PORT: "28080",
  WEB_PORT: "23000",
  AUTH_PORT: "28180",
  AUTH_ORIGIN: "http://keycloak:8080",
  WEB_ORIGIN: "http://frontend:3000",
});

function docker(...args) {
  return execFileSync("docker", args, { encoding: "utf8", timeout: 180000 }).trim();
}
const base = [
  "compose",
  "-p",
  project,
  "-f",
  "compose.yaml",
  "-f",
  "experiments/redeploy/compose.yaml",
];
function compose(...args) {
  return docker(...base, ...args);
}
const id = (name) => compose("ps", "-q", name);
const sql = readFileSync("experiments/redeploy/snapshot.sql", "utf8");
const snapshot = () =>
  JSON.parse(
    compose(
      "exec",
      "-T",
      "db",
      "psql",
      "-XqAt",
      "-v",
      "ON_ERROR_STOP=1",
      "-U",
      "flow",
      "-d",
      "flow",
      "-c",
      sql,
    ),
  );
assert.ok(
  !process.env.DOCKER_HOST && !process.env.DOCKER_CONTEXT,
  "Docker接続先の上書きを解除してください",
);
const endpoint = docker("context", "inspect", "--format", "{{.Endpoints.docker.Host}}");
assert.ok(/^(npipe|unix):/.test(endpoint), "ローカルDocker専用です");
const before = snapshot();
async function check() {
  const state = snapshot();
  verifyState(before, state);
  await verifyHttp(state.products, await reader(), 28080, 23000);
  verifyState(before, snapshot());
  console.log("5 products, 401/403,", Object.keys(state.tables).length, "tables unchanged");
}
await check();
const db = id("db");
const deploy = () =>
  promisify(execFile)(
    "docker",
    [
      ...base,
      "up",
      "-d",
      "--no-deps",
      "--force-recreate",
      "--wait",
      "--wait-timeout",
      "150",
      "backend",
      "frontend",
    ],
    { timeout: 180000 },
  );
await deploy();
await check();
const first = [id("backend"), id("frontend")];
const token = await reader();
let pending = true;
let samples = 0;
let missed = 0;
const began = Date.now();
const rollout = deploy().finally(() => {
  pending = false;
});
async function observe() {
  while (pending) {
    samples++;
    const table = await fetch("http://127.0.0.1:23000/", {
      headers: { cookie: "flow=" + token },
      signal: AbortSignal.timeout(1500),
      redirect: "error",
    })
      .then(async (r) => r.ok && (await r.text()).includes(">PH-001<"))
      .catch(() => false);
    if (!table) missed++;
    await delay(500);
  }
}
await Promise.all([rollout, observe()]);
console.log("Warehouse samples", samples, "unavailable", missed, "elapsed ms", Date.now() - began);
const api = id("backend");
assert.ok(api && api !== first[0] && id("frontend") !== first[1]);
assert.equal(id("db"), db);
await check();

// Only exercise the freshly created local container. Do not affect Compose's development API.
assert.equal(docker("inspect", "--format", "{{.Config.Image}}", api), "efl-p7-backend:local");
assert.equal(
  docker("inspect", "--format", '{{index .Config.Labels "com.docker.compose.project"}}', api),
  project,
);
const start = Date.now();
docker("exec", api, "bash", "-ec", "kill -TERM 1");
let failures = 0;
while (Date.now() - start < 120000) {
  const ok = await fetch("http://127.0.0.1:28080/health", { signal: AbortSignal.timeout(1000) })
    .then((r) => r.ok)
    .catch(() => false);
  if (!ok) failures++;
  if (failures && ok && docker("inspect", "--format", "{{.RestartCount}}", api) === "1") break;
  await delay(500);
}
assert.ok(failures && Date.now() - start < 120000, "APIの停止と自動復旧を確認できません");
console.log("Health failures", failures, "elapsed ms", Date.now() - start);
await check();
