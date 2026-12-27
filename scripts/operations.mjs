import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";

const baseline = {
  db: 0,
  backend: 0,
  frontend: 0,
  keycloak: 1,
  broker: 0,
  apiJars: 0,
  shipmentJars: 1,
};
export function assess(service, findings, now = Date.now()) {
  assert.ok(Object.hasOwn(baseline, service));
  let high = 0,
    critical = 0,
    blocked = false;
  for (const item of findings) {
    if (item.Severity === "CRITICAL") {
      critical++;
      blocked = true;
      continue;
    }
    assert.equal(item.Severity, "HIGH");
    high++;
    const jdk =
      service === "keycloak" &&
      item.VulnerabilityID === "CVE-2026-91403" &&
      item.PkgName === "java-21-openjdk-headless" &&
      item.InstalledVersion === "1:21.0.13.1.2-1.2.el9" &&
      !item.FixedVersion;
    const bundled =
      service === "shipmentJars" &&
      item.PkgPath === "beam-vendor-grpc-1_69_0-0.1.jar" &&
      item.VulnerabilityID === "CVE-2026-102554" &&
      item.PkgName === "com.google.guava:guava" &&
      item.InstalledVersion === "33.3.1-jre" &&
      item.FixedVersion === "33.7.2-android";
    if (!(jdk || bundled) || high > 1 || now >= Date.parse("2027-01-05T00:00:00+09:00"))
      blocked = true;
  }
  return { high, critical, increased: high > baseline[service], blocked };
}

export function checkJarCoverage(files, packages) {
  const paths = new Set(packages.filter((p) => p.Name && p.Version).map((p) => p.FilePath));
  const jars = files.filter((file) => file.endsWith(".jar"));
  assert.ok(jars.length, "No JAR files to scan");
  for (const jar of jars) assert.ok(paths.has(jar), "Unanalyzed JAR: " + jar);
  const vendor = "beam-vendor-grpc-1_69_0-0.1.jar";
  if (paths.has(vendor))
    assert.ok(
      packages.some(
        (p) =>
          p.FilePath === vendor &&
          p.Name === "com.google.guava:guava" &&
          p.Version === "33.3.1-jre",
      ),
      "Recheck bundled Guava analysis",
    );
}

export function healthy(states, services) {
  for (const name of services) {
    const rows = states.filter((s) => s.Service === name);
    assert.equal(rows.length, 1, name);
    assert.equal(rows[0].State, "running", name);
    assert.equal(rows[0].Health, "healthy", name);
  }
}

if (import.meta.main) {
  const names = ["db", "backend", "frontend", "keycloak"];
  const output = execFileSync("docker", ["compose", "ps", "--all", "--format", "json", ...names], {
    encoding: "utf8",
  }).trim();
  healthy(
    output.startsWith("[")
      ? JSON.parse(output)
      : output.split(/\r?\n/).map((line) => JSON.parse(line)),
    names,
  );
  for (const name of names) {
    const id = execFileSync("docker", ["compose", "ps", "-q", name], { encoding: "utf8" }).trim();
    const config = execFileSync(
      "docker",
      [
        "inspect",
        "--format",
        "{{.Config.User}}|{{json .HostConfig.CapDrop}}|{{json .HostConfig.SecurityOpt}}",
        id,
      ],
      { encoding: "utf8" },
    ).trim();
    const [user, caps, security] = config.split("|");
    assert.ok(
      JSON.parse(security).some((opt) => /^no-new-privileges(:true)?$/.test(opt)),
      name,
    );
    if (name !== "db") {
      assert.ok(user && !/^(root|0)(:|$)/.test(user), name);
      assert.ok(JSON.parse(caps).includes("ALL"), name);
    }
  }
  console.log("Healthy:", names.join(", "));
}
