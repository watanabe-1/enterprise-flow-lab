import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { mkdirSync } from "node:fs";
import { join } from "node:path";
import { scanArchive } from "../../scripts/security.mjs";
import { digest, findings, services } from "./evidence.mjs";

export const platform = "linux/amd64";
export function run(file, args, extra = {}) {
  return execFileSync(file, args, { encoding: "utf8", timeout: 600000, ...extra }).trim();
}
export function localEngine() {
  assert.ok(
    !process.env.DOCKER_HOST && !process.env.DOCKER_CONTEXT,
    "Docker接続先を確認してください",
  );
  assert.match(
    run("docker", ["context", "inspect", "--format", "{{.Endpoints.docker.Host}}"]),
    /^(npipe|unix):/,
  );
}
export function inspectArchive(dir, ref) {
  localEngine();
  mkdirSync(dir);
  const archive = join(dir, "image.tar");
  const manifest = run("docker", [
    "image",
    "inspect",
    "--platform",
    platform,
    "--format",
    "{{.Id}}",
    ref,
  ]);
  assert.match(manifest, digest);
  run("docker", ["image", "save", "--platform", platform, "-o", archive, ref]);
  const entry = (name) => JSON.parse(run("tar", ["-xOf", archive, name]));
  const descriptors = entry("index.json").manifests;
  assert.equal(descriptors.length, 1);
  assert.equal(descriptors[0].digest, manifest, "保存した実体が変化");
  const blob = (id) => {
    assert.match(id, digest);
    return entry("blobs/sha256/" + id.slice(7));
  };
  const id = blob(manifest).config.digest;
  const config = blob(id);
  assert.equal(config.os + "/" + config.architecture, platform);
  const revision = config.config.Labels?.["org.opencontainers.image.revision"];
  const report = scanArchive(dir);
  const issues = findings(report, id);
  console.log(ref, "manifest", manifest, "config", id, "HIGH/CRITICAL", issues.length);
  return { ref, archive, id, manifest, revision, issues };
}

export function build(revision, service) {
  localEngine();
  assert.match(revision, /^[0-9a-f]{40}$/);
  assert.ok(services.includes(service));
  const ref = "efl-p8-" + service + ":" + revision;
  const dockerfile = "experiments/redeploy/Dockerfile";
  const input = execFileSync(
    "git",
    [
      "archive",
      "--format=tar",
      revision,
      "--",
      dockerfile,
      "backend/pom.xml",
      "backend/src/main",
      "frontend/app",
      "frontend/bun.lock",
      "frontend/package.json",
      "frontend/tsconfig.json",
    ],
    { maxBuffer: 32 * 1024 * 1024 },
  );
  run(
    "docker",
    [
      "build",
      "--platform",
      platform,
      "--target",
      service,
      "--label",
      "org.opencontainers.image.revision=" + revision,
      "-t",
      ref,
      "-f",
      dockerfile,
      "-",
    ],
    { input },
  );
  return ref;
}
