import assert from "node:assert/strict";
import { reader } from "./reader.mjs";
const token = await reader();

async function request(url, headers = { authorization: "Bearer " + token }) {
  const response = await fetch(url, { headers, signal: AbortSignal.timeout(10000) });
  assert.equal(response.status, 200, url);
  return response;
}

const products = await (
  await request(`http://127.0.0.1:${process.env.API_PORT || 8080}/api/products`)
).json();
const html = await (
  await request(`http://127.0.0.1:${process.env.WEB_PORT || 3000}`, { cookie: "flow=" + token })
).text();
const table = html.match(/<tbody>(.*?)<\/tbody>/s)?.[1];
assert.ok(!html.includes(token), "The access token must not appear in rendered HTML");
assert.ok(table, "Missing product table");
assert.equal(table.match(/<tr>/g)?.length ?? 0, products.length);
const htmlText = (value) =>
  value
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;")
    .replaceAll("'", "&#x27;");
for (const product of products) {
  const row = table.split("</tr>").find((row) => row.includes(`>${product.sku}<`));
  assert.ok(row?.includes(htmlText(product.name)), product.sku);
  assert.ok(row.includes(product.serialized ? "個品管理" : "数量管理"));
}
console.log(`Verified ${products.length} products in API and HTML`);
