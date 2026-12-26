import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { randomBytes } from "node:crypto";
import { readFileSync } from "node:fs";
import { homedir } from "node:os";
import { join, resolve } from "node:path";

const config = join(homedir(), ".kube", "efl-p7.yaml");
const namespace = "efl-p7";
const context = "kind-efl-p7";
const node = "efl-p7-control-plane";
assert.equal(resolve(process.env.KUBECONFIG || "."), config, "専用のKUBECONFIGを指定してください");
assert.ok(!process.env.DOCKER_HOST && !process.env.DOCKER_CONTEXT, "Docker接続先の上書きは禁止");
const docker = (...args) =>
  execFileSync("docker", args, { encoding: "utf8", timeout: 15000 }).trim();
assert.match(
  docker("context", "inspect", "--format", "{{.Endpoints.docker.Host}}"),
  /^(npipe|unix):/,
);
const endpoint = docker("port", node, "6443/tcp");
assert.match(endpoint, /^127\.0\.0\.1:\d+$/);
for (const [inside, outside] of [
  [30080, 38080],
  [30180, 38180],
  [30300, 33000],
]) {
  assert.equal(docker("port", node, inside + "/tcp"), "127.0.0.1:" + outside);
}
export const flags = ["--kubeconfig", config, "--context", context, "-n", namespace];
export function kubectl(args, input) {
  return execFileSync("kubectl", [...flags, ...args], {
    encoding: "utf8",
    input,
    timeout: 260000,
  }).trim();
}
assert.equal(kubectl(["config", "current-context"]), context);
assert.equal(
  kubectl(["config", "view", "--minify", "-o", "jsonpath={.clusters[0].cluster.server}"]),
  "https://" + endpoint,
);
assert.equal(kubectl(["get", "nodes", "-o", "name"]), "node/" + node);

export function deploy() {
  const exists = (type, name) => kubectl(["get", type, name, "--ignore-not-found", "-o", "name"]);
  if (!exists("namespace", namespace)) kubectl(["create", "namespace", namespace]);
  const realm = "auth/flow-realm.json";
  if (!exists("configmap", "flow-realm"))
    kubectl(["create", "configmap", "flow-realm", "--from-file=" + realm]);
  function secret(name, keys) {
    if (exists("secret", name)) return;
    assert.ok(!exists("pvc", "pgdata"), "既存DBの認証情報を確認してください");
    const stringData = Object.fromEntries(
      keys.map((key) => [key, randomBytes(32).toString("hex")]),
    );
    kubectl(
      ["create", "-f", "-"],
      JSON.stringify({ apiVersion: "v1", kind: "Secret", metadata: { name }, stringData }),
    );
  }
  secret("database", ["password"]);
  const keys = [...readFileSync(realm, "utf8").matchAll(/\$\{((?:LOGIN|VERIFY)_[A-Z_]+)\}/g)].map(
    (m) => m[1],
  );
  assert.equal(new Set(keys).size, 14);
  secret("realm-credentials", keys);
  console.log(kubectl(["apply", "-k", import.meta.dirname, "--dry-run=server"]));
  console.log(kubectl(["apply", "-k", import.meta.dirname]));
  for (const name of ["db", "keycloak", "backend", "frontend"]) {
    console.log(kubectl(["rollout", "status", "deployment/" + name, "--timeout=240s"]));
  }
}
