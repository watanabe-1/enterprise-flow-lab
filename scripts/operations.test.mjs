import { test } from "node:test";
import assert from "node:assert/strict";
import { assess, healthy } from "./operations.mjs";
test("既知の重大検出も版・対象・修正版が変われば再確認する", () => {
  const known = {
    Severity: "CRITICAL",
    VulnerabilityID: "CVE-2023-45853",
    PkgName: "zlib1g",
    InstalledVersion: "1:1.2.13.dfsg-1+deb12u1",
  };
  assert.equal(assess("frontend", [known]).blocked, false);
  for (const delta of [
    { FixedVersion: "2" },
    { InstalledVersion: "2" },
    { PkgName: "other" },
    { VulnerabilityID: "new" },
  ])
    assert.equal(assess("frontend", [{ ...known, ...delta }]).blocked, true);
  assert.ok(assess("db", [known]).blocked);
  assert.ok(assess("frontend", [known, known]).blocked);
  assert.ok(assess("broker", [{ Severity: "HIGH" }]).increased);
  assert.throws(() => assess("db", [{}]));
});
test("監視対象の停止・欠落・重複と不健康を区別する", () => {
  const db = { Service: "db", State: "running", Health: "healthy" };
  healthy([db], ["db"]);
  for (const rows of [[], [db, db], [{ ...db, State: "exited" }], [{ ...db, Health: "unhealthy" }]])
    assert.throws(() => healthy(rows, ["db"]));
});
