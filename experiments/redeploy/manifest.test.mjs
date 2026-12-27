import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { readFileSync } from "node:fs";
import { test } from "bun:test";

const dir = import.meta.dir;
const objects = execFileSync("kubectl", ["kustomize", dir], { encoding: "utf8" })
  .trim()
  .split(/^---\s*$/m)
  .map((doc) => Bun.YAML.parse(doc));
const get = (kind, name) => {
  const found = objects.filter((o) => o.kind === kind && o.metadata.name === name);
  assert.equal(found.length, 1, kind + " " + name);
  return found[0].spec;
};
const pod = (name) => get("Deployment", name).template.spec;
const app = (name) => pod(name).containers[0];

test("Composeと開発環境で検証したイメージの版を維持する", () => {
  const compose = Bun.YAML.parse(readFileSync(dir + "/../../compose.yaml", "utf8"));
  for (const name of ["db", "keycloak"]) {
    assert.equal(
      app(name).image,
      compose.services[name].image.replace("${COMPOSE_PROJECT_NAME}", "efl-p7"),
    );
  }
  const bases = (file) =>
    new Set(
      Array.from(
        readFileSync(file, "utf8").matchAll(/^FROM (\S+) AS (?!\S+-tools$)/gm),
        (m) => m[1],
      ),
    );
  assert.deepEqual(bases(dir + "/Dockerfile"), bases(dir + "/../../.devcontainer/Dockerfile"));
});

test("4サービスを専用名前空間に閉じ、DBをホストに公開しない", () => {
  assert.equal(objects.length, 9);
  for (const o of objects) assert.equal(o.metadata.namespace, "efl-p7");
  for (const name of ["db", "keycloak", "backend", "frontend"]) {
    const service = get("Service", name);
    assert.deepEqual(service.selector, get("Deployment", name).template.metadata.labels);
    assert.equal(pod(name).automountServiceAccountToken, false);
    assert.equal(app(name).imagePullPolicy, "Never");
    assert.ok(app(name).readinessProbe);
  }
  assert.equal(get("Service", "db").type ?? "ClusterIP", "ClusterIP");
  const claim = pod("db").volumes[0].persistentVolumeClaim.claimName;
  assert.deepEqual(get("PersistentVolumeClaim", claim).accessModes, ["ReadWriteOnce"]);
  assert.equal(get("Deployment", "db").strategy.type, "Recreate");
});

test("認証・DBの秘密を参照で渡し、検査用のURLと転送先を一致させる", () => {
  const env = (name, key) => app(name).env.find((e) => e.name === key);
  assert.deepEqual(env("db", "POSTGRES_PASSWORD").valueFrom.secretKeyRef, {
    name: "database",
    key: "password",
  });
  assert.deepEqual(
    env("db", "POSTGRES_PASSWORD").valueFrom,
    env("backend", "DB_PASSWORD").valueFrom,
  );
  assert.equal(app("keycloak").envFrom[0].secretRef.name, "realm-credentials");
  const kind = Bun.YAML.parse(readFileSync(dir + "/kind.yaml", "utf8"));
  assert.equal(kind.networking.apiServerAddress, "127.0.0.1");
  assert.equal(kind.nodes.length, 1);
  const ports = kind.nodes[0].extraPortMappings;
  assert.equal(ports.length, 3);
  for (const [name, port] of [
    ["frontend", 33000],
    ["backend", 38080],
    ["keycloak", 38180],
  ]) {
    const service = get("Service", name);
    assert.equal(service.type, "NodePort");
    const map = ports.find((p) => p.containerPort === service.ports[0].nodePort);
    assert.equal(map.listenAddress, "127.0.0.1");
    assert.equal(map.hostPort, port);
  }
  for (const name of ["backend", "frontend"]) {
    assert.equal(env(name, "AUTH_ORIGIN").value, env("keycloak", "KC_HOSTNAME").value);
    assert.ok(app(name).livenessProbe && app(name).startupProbe);
    assert.equal(get("Deployment", name).strategy.rollingUpdate.maxUnavailable, 0);
  }
  assert.equal(env("frontend", "WEB_ORIGIN").value, env("keycloak", "WEB_ORIGIN").value);
});
