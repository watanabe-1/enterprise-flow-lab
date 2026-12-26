import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { openSync, closeSync } from "node:fs";
import { setTimeout as delay } from "node:timers/promises";
import { kubectl } from "../redeploy/cluster.mjs";
import { check, snapshot, token } from "../redeploy/warehouse.mjs";
import { services, verifyPair } from "./evidence.mjs";
import { run } from "./artifacts.mjs";
import { prepare } from "./prepare.mjs";
import { compare } from "./compare.mjs";
import { allow, trial } from "./pipeline.mjs";

const node = "efl-p7-control-plane";
const api = "http://backend:8080";
const wrong = "http://127.0.0.1:18081";
const get = (...args) => JSON.parse(kubectl(["get", ...args, "-o", "json"]));
const map = (fn) => Object.fromEntries(services.map((s) => [s, fn(s)]));
const ids = (images) => map((s) => images[s].id);
function state() {
  return map((s) => {
    const pods = get("pods", "-l", "app=" + s).items.filter((p) => !p.metadata.deletionTimestamp);
    assert.equal(pods.length, 1, s);
    const pod = pods[0],
      c = pod.status.containerStatuses[0];
    assert.ok(c.ready && c.name === s, s + " not ready");
    const deploy = get("deployment/" + s);
    const spec = deploy.spec.template.spec.containers[0];
    assert.ok(
      spec.name === s &&
        spec.imagePullPolicy === "Never" &&
        spec.image === pod.spec.containers[0].image,
    );
    return {
      uid: pod.metadata.uid,
      id: c.imageID,
      ref: spec.image,
      generation: deploy.metadata.generation,
      url: spec.env.find((e) => e.name === "API_URL")?.value,
    };
  });
}
function nodeID(ref) {
  return run("docker", [
    "exec",
    node,
    "crictl",
    "inspecti",
    "-o",
    "go-template",
    "--template",
    "{{.status.id}}",
    "docker.io/library/" + ref,
  ]);
}
function load(image) {
  const fd = openSync(image.archive, "r");
  try {
    execFileSync(
      "docker",
      [
        "exec",
        "-i",
        node,
        "ctr",
        "-n",
        "k8s.io",
        "images",
        "import",
        "--platform",
        "linux/amd64",
        "-",
      ],
      { stdio: [fd, "ignore", "inherit"], timeout: 240000 },
    );
  } finally {
    closeSync(fd);
  }
  assert.equal(nodeID(image.ref), image.id, "ノードへの取込結果が不一致");
}
function verifyRunning(images, url) {
  const running = state();
  verifyPair(ids(images), ids(running));
  for (const s of services) assert.equal(running[s].ref, images[s].ref);
  assert.equal(running.frontend.url, url);
  console.log("Running", running.backend.id, running.frontend.id, url);
}

function configure(images, url) {
  for (const s of services) assert.equal(nodeID(images[s].ref), images[s].id);
  for (const s of services) {
    const container = { name: s, image: images[s].ref };
    if (s === "frontend") container.env = [{ name: "API_URL", value: url }];
    const patch = { spec: { template: { spec: { containers: [container] } } } };
    kubectl(["patch", "deployment/" + s, "--type=strategic", "-p", JSON.stringify(patch)]);
  }
  for (const s of services) kubectl(["rollout", "status", "deployment/" + s, "--timeout=120s"]);
  verifyRunning(images, url);
}
async function accessible() {
  const start = Date.now();
  while (Date.now() - start < 45000) {
    const ok = await Promise.all(
      ["38080/health", "33000/"].map((path) =>
        fetch("http://127.0.0.1:" + path, {
          redirect: "error",
          headers: { connection: "close" },
          signal: AbortSignal.timeout(1600),
        })
          .then((r) => r.ok)
          .catch(() => false),
      ),
    );
    if (ok.every(Boolean)) return;
    await delay(600);
  }
  throw Error("転送先の応答なし");
}
async function verifyBusiness(before) {
  await accessible();
  const response = await fetch("http://127.0.0.1:33000/", {
    headers: { cookie: "flow=" + (await token()), connection: "close" },
    redirect: "error",
    signal: AbortSignal.timeout(10000),
  });
  const html = await response.text();
  if (
    response.ok &&
    html.includes("利用権限または接続を確認してください。") &&
    !html.includes(">PH-001<")
  )
    throw Error("WAREHOUSE_UNAVAILABLE");
  await check(before);
  run(process.execPath, ["experiments/redeploy/browser.mjs"], {
    stdio: ["ignore", "pipe", "inherit"],
  });
  console.log("Chrome login and five products verified");
}

async function exercise(candidate) {
  const { previous, delta, migrationsChanged } = compare(candidate);
  const evidence = { delta, migrationsChanged };
  const before = snapshot();
  assert.equal(Object.keys(before.tables).length, 26);
  await verifyBusiness(before);
  verifyRunning(previous, api);
  for (const s of services) assert.equal(nodeID(previous[s].ref), previous[s].id);
  const initial = state();
  const ready = (report) => {
    allow(report);
    assert.deepEqual(state(), initial, "検査中に配備先が変化");
  };
  // Inject only into copies of the report. No business data or migrations are altered.
  const test = structuredClone(evidence);
  test.delta.backend.added.push("CRITICAL synthetic");
  allow(evidence);
  for (const [bad, reason] of [
    [test, /new finding/],
    [{ ...evidence, delta: {} }, /missing scan/],
    [{ ...evidence, migrationsChanged: true }, /migration/],
  ]) {
    await assert.rejects(
      trial({ before: () => ready(bad), apply: () => assert.fail("unexpected change") }),
      reason,
    );
  }
  assert.deepEqual(state(), initial);
  console.log(
    "Rejected new finding, missing scan and migration; pod UIDs and deployment generations unchanged",
  );
  for (const s of services) load(candidate.images[s]);
  const restore = async () => {
    const start = Date.now();
    configure(previous, api);
    await verifyBusiness(before);
    console.log("RESTORED", Date.now() - start, "ms");
  };
  for (const url of [api, wrong]) {
    const start = Date.now();
    await trial({
      before: () => {
        allow(evidence);
        assert.equal(run("git", ["rev-parse", "HEAD"]), candidate.revision);
        verifyRunning(previous, api);
      },
      apply: () => configure(candidate.images, url),
      verify: () => verifyBusiness(before),
      restore,
    });
    if (url === wrong) {
      await restore();
      throw Error("障害を検出できませんでした");
    }
    console.log("HEALTHY candidate", Date.now() - start, "ms");
    await restore();
  }
}

assert.equal(run("git", ["status", "--porcelain"]), "", "未コミット変更を確認してください");
await prepare(exercise);
