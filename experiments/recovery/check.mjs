import assert from "node:assert/strict";
import { createHash } from "node:crypto";

export const limits = { ageMs: 60_000, outageMs: 300_000, missing: 1 };
export function checksum(bytes) {
  return createHash("sha256").update(bytes).digest("hex");
}
export function checkArchive(bytes, digest) {
  assert.ok(bytes.length > 0);
  assert.equal(checksum(bytes), digest, "退避ファイルの不一致");
}
export function checkSnapshot(expected, actual) {
  assert.match(expected.system, /^[1-9]\d*$/);
  assert.match(actual.system, /^[1-9]\d*$/);
  assert.notEqual(actual.system, expected.system, "復元先が元サーバーと同一");
  for (const name of [
    "logistics_doc",
    "inventory_balance",
    "journal",
    "settlement",
    "annual_opening",
    "open_items",
    "flyway_schema_history",
  ]) {
    assert.match(expected.rows[name], /^[a-f0-9]{64}$/, name);
  }
  assert.deepEqual(actual.rows, expected.rows, "退避時点との不一致");
  assert.deepEqual(actual.sequences, expected.sequences, "採番状態の不一致");
}
export function checkTime(ageMs, outageMs) {
  assert.ok(ageMs >= 0 && ageMs <= limits.ageMs, "退避間隔超過");
  assert.ok(outageMs >= 0 && outageMs <= limits.outageMs, "復旧時間超過");
}
export function missingKeys(source, restored, expected) {
  assert.equal(new Set(source).size, source.length);
  assert.equal(new Set(restored).size, restored.length);
  assert.ok(
    restored.every((k) => source.includes(k)),
    "不明な決済",
  );
  const missing = source.filter((k) => !restored.includes(k));
  assert.ok(missing.length <= limits.missing, "許容件数超過");
  assert.deepEqual(missing, expected, "決済の差異");
  return missing;
}
