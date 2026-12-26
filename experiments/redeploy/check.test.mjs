import assert from "node:assert/strict";
import test from "node:test";
import { verifyCatalog, verifyState } from "./check.mjs";

const rows = [
  ["AC-001", "USBハブ", false],
  ["HA-001", "空気清浄機", false],
  ["PC-001", "ノートPC", true],
  ["PH-001", "スマートフォン", true],
  ["SIM-001", "通信SIM", true],
];
const products = rows.map(([sku, name, serialized]) => ({
  sku,
  name,
  serialized,
  retired: false,
  version: 0,
}));
const html =
  "<tbody>" +
  rows
    .map(
      ([sku, name, serial]) =>
        "<tr><td>" +
        sku +
        "</td><td>" +
        name +
        "</td><td>" +
        (serial ? "個品管理" : "数量管理") +
        "</td></tr>",
    )
    .join("") +
  "</tbody>";

test("初期5商品をSKUごとにDB、API、HTMLで照合する", () => {
  verifyCatalog(products, products, html);
  assert.throws(() => verifyCatalog(products.slice(1), products, html));
  assert.throws(() => verifyCatalog(products, products.with(0, products[1]), html));
  assert.throws(() => verifyCatalog(products, products, html.replace("USBハブ", "別商品")));
  assert.throws(() => verifyCatalog(products, products, html.replace("個品管理", "数量管理")));
});

test("件数が等しくてもDBの再初期化や業務データ変更は失敗", () => {
  const before = {
    system: "111",
    tables: {
      product: "a".repeat(64),
      journal: "b".repeat(64),
      inventory_balance: "c".repeat(64),
      logistics_event: "d".repeat(64),
      product_audit: "e".repeat(64),
    },
  };
  verifyState(before, structuredClone(before));
  assert.throws(() => verifyState(before, { ...before, system: "222" }));
  assert.throws(() =>
    verifyState(before, { ...before, tables: { ...before.tables, journal: "c" } }),
  );
  assert.throws(() => verifyState({}, {}));
});
