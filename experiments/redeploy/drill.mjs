import assert from "node:assert/strict";
import { execFile } from "node:child_process";
import { promisify } from "node:util";
import { setTimeout as delay } from "node:timers/promises";
import { flags, kubectl } from "./cluster.mjs";
import { check, snapshot, token } from "./warehouse.mjs";

function pod(name) {
  const pods = JSON.parse(kubectl(["get", "pods", "-l", "app=" + name, "-o", "json"])).items.filter(
    (p) => !p.metadata.deletionTimestamp,
  );
  assert.equal(pods.length, 1, name);
  const p = pods[0];
  const c = p.status.containerStatuses[0];
  return {
    name: p.metadata.name,
    uid: p.metadata.uid,
    image: c.imageID,
    ready: c.ready,
    restarts: c.restartCount,
  };
}
const before = snapshot();
await check(before);
const database = pod("db");
const names = ["backend", "frontend"];
const old = names.map(pod);
assert.ok(old.every((p) => p.ready && p.image));
const access = await token();
async function lookup() {
  try {
    const response = await fetch("http://127.0.0.1:33000/", {
      headers: { connection: "close", cookie: "flow=" + access },
      redirect: "error",
      signal: AbortSignal.timeout(1500),
    });
    return response.ok && (await response.text()).includes(">PH-001<");
  } catch {
    return false;
  }
}
assert.ok(await lookup());
let pending = true;
const start = Date.now();
const update = async () => {
  const run = (...args) => promisify(execFile)("kubectl", [...flags, ...args], { timeout: 250000 });
  await run("rollout", "restart", "deployment/backend", "deployment/frontend");
  await Promise.all(
    names.map((n) => run("rollout", "status", "deployment/" + n, "--timeout=240s")),
  );
};
async function observe() {
  let samples = 0,
    missed = 0;
  while (pending) {
    samples++;
    if (!(await lookup())) missed++;
    await delay(500);
  }
  console.log(
    "Warehouse samples",
    samples,
    "unavailable",
    missed,
    "elapsed ms",
    Date.now() - start,
  );
}
await Promise.all([
  update().finally(() => {
    pending = false;
  }),
  observe(),
]);
const current = names.map(pod);
for (const [i, p] of current.entries()) {
  assert.notEqual(p.uid, old[i].uid);
  assert.equal(p.image, old[i].image);
  assert.ok(p.ready);
  console.log(old[i].name, "->", p.name, "same image", p.image);
}
// Deployment status can precede convergence of the local forwarding path.
const readyStart = Date.now();
let attempts = 0;
while (true) {
  attempts++;
  const ok = await fetch("http://127.0.0.1:38080/health", {
    headers: { connection: "close" },
    signal: AbortSignal.timeout(1500),
  })
    .then((r) => r.ok)
    .catch(() => false);
  const ready = ok && (await lookup());
  assert.ok(Date.now() - readyStart < 45000, "配備後に転送先が復旧しません");
  if (ready) break;
  await delay(500);
}
console.log("Post-rollout access attempts", attempts, "elapsed ms", Date.now() - readyStart);
await check(before);

const api = current[0];
const target = "pod/" + api.name;
const fault = Date.now();
kubectl([
  "exec",
  target,
  "--",
  "bash",
  "-ec",
  'pid=$(cat /tmp/flow-java.pid); [[ $pid =~ ^[0-9]+$ && $pid -gt 1 && $(cat /proc/$pid/comm) == java ]]; kill -STOP "$pid"',
]);
let failures = 0,
  unready = false,
  restored = false;
try {
  while (Date.now() - fault < 120000) {
    const p = pod("backend");
    assert.equal(p.uid, api.uid);
    if (!p.ready && !unready) {
      unready = true;
      console.log("Not ready ms", Date.now() - fault);
    }
    if (!(await lookup())) failures++;
    else if (p.ready && p.restarts === api.restarts + 1) {
      restored = true;
      break;
    }
    await delay(500);
  }
  assert.ok(
    restored && Date.now() - fault < 120000 && unready && failures > 0,
    "応答断と復旧を確認できません",
  );
  console.log("Warehouse failures", failures, "restarts +1, recovered ms", Date.now() - fault);
} finally {
  if (!restored && pod("backend").uid === api.uid && pod("backend").restarts === api.restarts) {
    kubectl(["exec", target, "--", "bash", "-ec", 'kill -CONT "$(cat /tmp/flow-java.pid)"']);
  }
}
const events = JSON.parse(
  kubectl(["get", "events", "--field-selector", "involvedObject.uid=" + api.uid, "-o", "json"]),
).items;
assert.ok(
  events.some((e) => e.reason === "Killing" && e.message.includes("failed liveness probe")),
);
console.log("Liveness failure confirmed");
assert.deepEqual(pod("db"), database);
await check(before);
