import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";

const baseline = { db: 3, backend: 21, frontend: 11, keycloak: 1, broker: 0 };
export function assess(service, findings) {
  assert.ok(Object.hasOwn(baseline, service));
  let high = 0,
    critical = 0,
    blocked = false;
  for (const item of findings) {
    if (item.Severity === "HIGH") high++;
    else {
      assert.equal(item.Severity, "CRITICAL");
      critical++;
      if (
        service !== "frontend" ||
        item.VulnerabilityID !== "CVE-2023-45853" ||
        item.PkgName !== "zlib1g" ||
        item.InstalledVersion !== "1:1.2.13.dfsg-1+deb12u1" ||
        item.FixedVersion ||
        critical > 1
      )
        blocked = true;
    }
  }
  return { high, critical, increased: high > baseline[service], blocked };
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
  console.log("Healthy:", names.join(", "));
}
