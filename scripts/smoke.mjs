import assert from "node:assert/strict";

async function request(url) {
  const response = await fetch(url, { signal: AbortSignal.timeout(10000) });
  assert.equal(response.status, 200, url);
  return response;
}

const products = await (
  await request(`http://127.0.0.1:${process.env.API_PORT || 8080}/api/products`)
).json();
const html = await (await request(`http://127.0.0.1:${process.env.WEB_PORT || 3000}`)).text();
const table = html.match(/<tbody>(.*?)<\/tbody>/s)?.[1];
assert.ok(table, "Missing product table");
assert.ok(products.some(({ sku }) => sku === "PH-001"));
assert.equal(table.match(/<tr>/g)?.length, products.length);
for (const product of products) {
  const row = table.split("</tr>").find((row) => row.includes(`>${product.sku}<`));
  assert.ok(row?.includes(product.name), product.sku);
  assert.ok(row.includes(product.serialized ? "個品管理" : "数量管理"));
}
console.log(`Verified ${products.length} products in API and HTML`);
