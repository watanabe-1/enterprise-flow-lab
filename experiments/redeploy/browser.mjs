import assert from "node:assert/strict";
import { createRequire } from "node:module";
import { kubectl } from "./cluster.mjs";
import { snapshot } from "./warehouse.mjs";
import { verifyState } from "./check.mjs";

const { chromium } = createRequire(new URL("../../frontend/package.json", import.meta.url))(
  "@playwright/test",
);
const before = snapshot();
const browser = await chromium.launch({ channel: "chrome", headless: true });
try {
  const page = await browser.newPage();
  const web = "http://127.0.0.1:33000";
  const auth = "http://127.0.0.1:38180";
  await page.route("**/*", (route) =>
    [web, auth].includes(new URL(route.request().url()).origin) ? route.continue() : route.abort(),
  );
  await page.goto(web);
  await page.getByRole("link", { name: "ログイン" }).click();
  await page.locator("#username").fill("warehouse");
  assert.equal(new URL(page.url()).origin, auth);
  const encoded = kubectl([
    "get",
    "secret",
    "realm-credentials",
    "-o",
    "jsonpath={.data.LOGIN_WAREHOUSE}",
  ]);
  await page.locator("#password").fill(Buffer.from(encoded, "base64").toString());
  await page.locator("#kc-login").click();
  const table = page.getByRole("table", { name: "商品一覧" });
  await table.waitFor();
  await page.reload();
  await table.waitFor();
  await page.getByText("参照専用").waitFor();
  assert.equal(await page.getByRole("button", { name: "＋ 商品を登録" }).count(), 0);
  const rows = table.locator("tbody tr");
  assert.equal(await rows.count(), 5);
  for (const [i, p] of before.products.entries()) {
    const row = await rows.nth(i).innerText();
    assert.ok(
      row.includes(p.sku) &&
        row.includes(p.name) &&
        row.includes(p.serialized ? "個品管理" : "数量管理"),
    );
  }
  verifyState(before, snapshot());
  console.log(
    "Chrome",
    browser.version(),
    "warehouse login, reload, 5 SQL products, read only, DB unchanged",
  );
} finally {
  await browser.close();
}
