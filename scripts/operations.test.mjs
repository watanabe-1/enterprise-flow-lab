import { test } from "node:test";
import assert from "node:assert/strict";
import { assess, healthy, checkJarCoverage } from "./operations.mjs";
test("一部のJARや同梱依存が解析されなければ失敗する", () => {
  const driver = { FilePath: "driver.jar", Name: "org.postgresql:postgresql", Version: "42.7.15" };
  const vendor = {
    FilePath: "beam-vendor-grpc-1_69_0-0.1.jar",
    Name: "org.apache.beam:beam-vendor-grpc-1_69_0",
    Version: "0.1",
  };
  const guava = {
    FilePath: vendor.FilePath,
    Name: "com.google.guava:guava",
    Version: "33.3.1-jre",
  };
  const files = [driver.FilePath, vendor.FilePath];
  checkJarCoverage(files, [driver, vendor, guava]);
  assert.throws(() => checkJarCoverage(files, [driver]));
  assert.throws(() => checkJarCoverage(files, [driver, vendor]));
  assert.throws(() =>
    checkJarCoverage(files, [driver, vendor, { ...guava, FilePath: "guava.jar" }]),
  );
  assert.throws(() => checkJarCoverage([...files, "other.jar"], [driver, vendor, guava]));
});
test("期限内の個別の高リスクだけを許容する", () => {
  const now = Date.parse("2026-12-27");
  for (const [service, known] of [
    [
      "keycloak",
      {
        Severity: "HIGH",
        VulnerabilityID: "CVE-2026-91403",
        PkgName: "java-21-openjdk-headless",
        InstalledVersion: "1:21.0.13.1.2-1.2.el9",
      },
    ],
    [
      "shipmentJars",
      {
        Severity: "HIGH",
        VulnerabilityID: "CVE-2026-102554",
        PkgName: "com.google.guava:guava",
        InstalledVersion: "33.3.1-jre",
        PkgPath: "beam-vendor-grpc-1_69_0-0.1.jar",
        FixedVersion: "33.7.2-android",
      },
    ],
  ]) {
    assert.equal(assess(service, [known], now).blocked, false);
    for (const delta of [
      { Severity: "CRITICAL" },
      { FixedVersion: "2" },
      { InstalledVersion: "2" },
      { PkgName: "other" },
      { VulnerabilityID: "new" },
      ...(service === "shipmentJars" ? [{ PkgPath: "other" }] : []),
    ])
      assert.ok(assess(service, [{ ...known, ...delta }], now).blocked);
    assert.ok(assess("db", [known], now).blocked);
    assert.ok(assess(service, [known, known], now).blocked);
    assert.ok(assess(service, [known], Date.parse("2027-01-04T15:00Z")).blocked);
  }
  assert.ok(assess("broker", [{ Severity: "HIGH" }]).blocked);
  assert.throws(() => assess("db", [{}]));
});
test("監視対象の停止・欠落・重複と不健康を区別する", () => {
  const db = { Service: "db", State: "running", Health: "healthy" };
  healthy([db], ["db"]);
  for (const rows of [[], [db, db], [{ ...db, State: "exited" }], [{ ...db, Health: "unhealthy" }]])
    assert.throws(() => healthy(rows, ["db"]));
});
