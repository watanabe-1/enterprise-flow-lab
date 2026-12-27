import { scanCache } from "./quality-project.mjs";
import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { resolve, join } from "node:path";
import { chmodSync, readdirSync, lstatSync } from "node:fs";
import { temporaryDir, trivy } from "./security.mjs";
import { assess, checkJarCoverage } from "./operations.mjs";

const docker = (...args) =>
  execFileSync("docker", args, { encoding: "utf8", maxBuffer: 32 * 1024 * 1024 }).trim();
const blocked = [];
for (const module of ["backend", "experiments/shipments"])
  temporaryDir((dir) => {
    const jars = join(dir, "jars");
    const service = module === "backend" ? "apiJars" : "shipmentJars";
    const id = docker(
      "run",
      "-d",
      "--cap-drop",
      "ALL",
      "--security-opt",
      "no-new-privileges",
      "-v",
      resolve(module) + ":/source:ro",
      "-v",
      process.env.COMPOSE_PROJECT_NAME + "_maven-user:/home/ubuntu/.m2",
      "-w",
      "/source",
      docker("compose", "images", "-q", "backend"),
      "mvn",
      "-B",
      "-ntp",
      "org.apache.maven.plugins:maven-dependency-plugin:3.11.0:copy-dependencies",
      "-DoutputDirectory=/tmp/jars",
    );
    assert.match(id, /^[a-f0-9]{64}$/);
    try {
      if (docker("wait", id) !== "0") throw Error(docker("logs", id).slice(-2000));
      docker("cp", id + ":/tmp/jars", dir);
      assert.ok(lstatSync(jars).isDirectory());
      const files = readdirSync(jars);
      assert.ok(files.every((file) => lstatSync(join(jars, file)).isFile()));
      assert.ok(
        files.some((file) => file.endsWith(".jar")),
        "Missing Maven artifacts",
      );
      // Keep the host parent private. The capability-free scanner only sees this child.
      chmodSync(jars, 0o755);
      for (const file of files) chmodSync(join(jars, file), 0o644);
    } finally {
      docker("rm", id);
    }
    const report = JSON.parse(
      docker(
        "run",
        "--rm",
        "--cap-drop",
        "ALL",
        "--security-opt",
        "no-new-privileges",
        "-v",
        jars + ":/scan:ro",
        "-v",
        scanCache + ":/root/.cache/trivy",
        trivy,
        "rootfs",
        "--quiet",
        "--scanners",
        "vuln",
        "--pkg-types",
        "library",
        "--list-all-pkgs",
        "--severity",
        "HIGH,CRITICAL",
        "--format",
        "json",
        "/scan",
      ),
    );
    assert.ok(report.Results?.length, "Missing Trivy Java analysis for " + module);
    const packages = report.Results.flatMap((r) => r.Packages ?? []);
    const findings = report.Results.flatMap((r) => r.Vulnerabilities ?? []);
    console.log(module, packages.length, "HIGH/CRITICAL", findings.length);
    checkJarCoverage(readdirSync(jars), packages);
    assert.ok(packages.some((p) => p.Name === "org.postgresql:postgresql"));
    for (const v of findings)
      console.log(
        v.Severity,
        v.PkgName,
        v.PkgPath,
        v.InstalledVersion,
        v.FixedVersion || "unfixed",
        v.VulnerabilityID,
      );
    if (assess(service, findings).blocked) blocked.push(module);
  });
assert.deepEqual(blocked, []);
