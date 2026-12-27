import test from "node:test";
import assert from "node:assert/strict";
import { checkArchive, checksum, checkSnapshot, checkTime, missingKeys } from "./check.mjs";
import { measure } from "./cycle.mjs";

test("連結照会は全応答の残高と80件のp95を検査する", () => {
  const session = Array.from(
    { length: 20 },
    (_, i) => "0|-4000|0\nTime: " + (i + 1) + ".000 ms\n",
  ).join("");
  const responses = Array(4).fill(session);
  assert.deepEqual(measure(responses), { requests: 80, p95: 19 });
  assert.throws(() => measure(responses.slice(1)));
  assert.throws(() => measure([session.replace("-4000", "-3999"), ...responses.slice(1)]));
  assert.throws(() =>
    measure(
      responses.map((s) => s.replaceAll("19.000", "1001.000").replaceAll("20.000", "1002.000")),
    ),
  );
  assert.throws(() => measure(responses.map((s) => s.replace("Time:", ""))));
});

const rows = Object.fromEntries(
  [
    "logistics_doc",
    "inventory_balance",
    "journal",
    "settlement",
    "annual_opening",
    "open_items",
    "flyway_schema_history",
  ].map((name) => [name, checksum(name)]),
);
const backup = { system: "10", rows, sequences: { journal_id_seq: "7/true" } };
const target = { ...backup, system: "20" };

test("別サーバーでのみ再開判定を行う", () => {
  checkSnapshot(backup, target);
  assert.throws(() => checkSnapshot(backup, backup));
  assert.throws(() => checkSnapshot(backup, { ...target, system: "" }));
});

test("同じ件数での差し替え、照合漏れ、採番ずれは保留する", () => {
  for (const name of Object.keys(rows)) {
    const changed = { ...rows, [name]: checksum("modified") };
    assert.throws(() => checkSnapshot(backup, { ...target, rows: changed }));
    delete changed[name];
    assert.throws(() => checkSnapshot({ ...backup, rows: changed }, { ...target, rows: changed }));
  }
  assert.throws(() =>
    checkSnapshot(backup, { ...target, sequences: { journal_id_seq: "7/false" } }),
  );
});

test("空ファイルと破損を拒否する", () => {
  const data = Buffer.from("fixture");
  const digest = checksum(data);
  checkArchive(data, digest);
  assert.throws(() => checkArchive(Buffer.alloc(0), checksum("")));
  assert.throws(() => checkArchive(Buffer.from("Fixture"), digest));
});

test("退避後の依頼を1件だけ許可し、再送後は欠落と重複を拒否する", () => {
  const paid = ["first", "second"];
  assert.deepEqual(missingKeys(paid, ["first"], ["second"]), ["second"]);
  assert.deepEqual(missingKeys(paid, paid, []), []);
  assert.throws(() => missingKeys(paid, ["first"], []));
  assert.throws(() => missingKeys(paid, [], paid));
  assert.throws(() => missingKeys(paid, ["second"], ["second"]));
  assert.throws(() => missingKeys(paid, [...paid, "extra"], []));
  assert.throws(() => missingKeys(paid, [...paid, "second"], []));
});

test("時間上限ちょうどを許可し、超過・欠落・負数を拒否する", () => {
  checkTime(60000, 300000);
  for (const args of [
    [60001, 0],
    [0, 300001],
    [-1, 1],
    [1, -1],
    [NaN, 0],
    [0, undefined],
  ]) {
    assert.throws(() => checkTime(...args));
  }
});
