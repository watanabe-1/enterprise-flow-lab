import { scanCache } from "./quality-project.mjs";
import assert from "node:assert/strict";
import { assess } from "./operations.mjs";
import { execFileSync, spawnSync } from "node:child_process";
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

const scanner = "zricethezav/gitleaks:v8.30.1";
export const trivy = "aquasec/trivy:0.77.0";

export function temporaryDir(run) {
  const dir = mkdtempSync(join(tmpdir(), "efl-scan-"));
  try {
    run(dir);
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
}

function checkSecrets() {
  temporaryDir((dir) => {
    // Stage only indexed files. Never pass the working directory, .git or .env to the container.
    const scan = [
      "run",
      "--rm",
      "-v",
      dir + ":/src:ro",
      scanner,
      "dir",
      "--redact",
      "--no-banner",
      "--exit-code",
      "42",
      "/src",
    ];
    const fixture = join(dir, "synthetic.txt");
    writeFileSync(fixture, "api_key = " + "ghp_" + "abcdefghijklmnopqrstuvwx1234567890AB");
    const result = spawnSync("docker", scan, { stdio: "ignore" });
    assert.equal(result.status, 42, "Expected the fake credential to be detected");
    rmSync(fixture);
    execFileSync("git", ["checkout-index", "--all", "--prefix=" + dir.replaceAll("\\", "/") + "/"]);
    execFileSync("docker", scan, { stdio: "inherit" });
  });
}

export function scanArchive(dir) {
  const report = execFileSync(
    "docker",
    [
      "run",
      "--rm",
      "-v",
      dir + ":/scan:ro",
      "-v",
      scanCache + ":/root/.cache/trivy",
      trivy,
      "image",
      "--input",
      "/scan/image.tar",
      "--quiet",
      "--scanners",
      "vuln",
      "--pkg-types",
      "os",
      "--severity",
      "HIGH,CRITICAL",
      "--format",
      "json",
    ],
    { encoding: "utf8", maxBuffer: 32 * 1024 * 1024 },
  );
  return JSON.parse(report);
}

function checkImages() {
  const blocked = [];
  temporaryDir((dir) => {
    for (const service of ["db", "backend", "frontend", "keycloak", "broker"]) {
      const id = execFileSync(
        "docker",
        ["compose", "--profile", "stream", "images", "-q", service],
        {
          encoding: "utf8",
        },
      ).trim();
      assert.match(id, /^(sha256:)?[a-f0-9]{12,64}$/);
      console.log("OS inventory", service, id);
      const archive = join(dir, "image.tar");
      const reference = id.length === 64 ? "sha256:" + id : id;
      execFileSync("docker", ["image", "save", "-o", archive, reference], { stdio: "inherit" });
      const report = scanArchive(dir);
      const { Results, Metadata } = report;
      assert.ok(
        Metadata.OS && Results?.some((item) => item.Class === "os-pkgs"),
        "Missing OS analysis",
      );
      const findings = Results.flatMap((item) => item.Vulnerabilities ?? []);
      console.log(service, Metadata.OS.Family, Metadata.OS.Name, "HIGH/CRITICAL", findings.length);
      for (const item of findings)
        console.log(
          item.Severity,
          item.VulnerabilityID,
          item.PkgName,
          item.InstalledVersion,
          "->",
          item.FixedVersion || "no fix listed",
        );
      const risk = assess(service, findings);
      console.log(service, risk);
      if (risk.increased) console.warn("::warning::HIGH increased for " + service);
      if (risk.blocked) blocked.push(service);
      rmSync(archive);
    }
  });
  assert.deepEqual(blocked, [], "Review HIGH/CRITICAL OS findings");
}

if (import.meta.main) {
  if (process.argv[2] === "secrets") checkSecrets();
  else if (process.argv[2] === "images") checkImages();
  else throw Error("Expected secrets or images");
}
