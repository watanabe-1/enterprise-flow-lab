import assert from "node:assert/strict";

const initial = [
  ["AC-001", "USBハブ", false],
  ["HA-001", "空気清浄機", false],
  ["PC-001", "ノートPC", true],
  ["PH-001", "スマートフォン", true],
  ["SIM-001", "通信SIM", true],
];

export function verifyCatalog(db, api, html) {
  assert.deepEqual(api, db);
  assert.deepEqual(
    api.map((p) => [p.sku, p.name, p.serialized]),
    initial,
  );
  const table = html.match(/<tbody>(.*?)<\/tbody>/s)?.[1];
  assert.ok(table, "商品一覧なし");
  const rows = table.split("</tr>");
  assert.equal(rows.length - 1, initial.length);
  for (const [sku, name, serial] of initial) {
    const row = rows.find((r) => r.includes(">" + sku + "<"));
    assert.ok(row?.includes(">" + name + "<"), sku);
    assert.ok(row.includes(serial ? ">個品管理<" : ">数量管理<"), sku);
  }
}

export function verifyState(before, after) {
  assert.match(before.system, /^\d+$/);
  for (const table of [
    "product",
    "journal",
    "inventory_balance",
    "logistics_event",
    "product_audit",
  ]) {
    assert.match(before.tables[table], /^[a-f0-9]{64}$/, table);
  }
  assert.equal(after.system, before.system, "DBの識別子が変化");
  assert.deepEqual(after.tables, before.tables, "業務データが変化");
}

export async function verifyHttp(products, token, apiPort, webPort) {
  const api = "http://127.0.0.1:" + apiPort + "/api/products";
  const web = "http://127.0.0.1:" + webPort + "/";
  async function request(url, status, options = {}) {
    const response = await fetch(url, {
      ...options,
      headers: { connection: "close", ...options.headers },
      redirect: "error",
      signal: AbortSignal.timeout(10000),
    }).catch((error) => {
      throw new Error("HTTP検証失敗 " + url + " " + status, { cause: error });
    });
    assert.equal(response.status, status, url);
    return response;
  }
  const headers = { authorization: "Bearer " + token };
  await request(api, 401);
  // An empty body cannot create a product even if authorization regresses.
  await request(api, 403, { method: "POST", headers });
  const data = await (await request(api, 200, { headers })).json();
  const html = await (await request(web, 200, { headers: { cookie: "flow=" + token } })).text();
  assert.ok(!html.includes(token) && html.includes("参照専用"));
  verifyCatalog(products, data, html);
}
