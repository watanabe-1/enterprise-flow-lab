import { expect, test } from "@playwright/test";

test("商品マスタの追跡区分を確認して再読み込みする", async ({ page, request }) => {
  await page.goto("http://frontend:3000");
  await page.getByRole("link", { name: "ログイン" }).click();
  await page.locator("#username").fill("warehouse");
  await page.locator("#password").fill(process.env.LOGIN_WAREHOUSE!);
  await page.locator("#kc-login").click();
  await expect(page.getByRole("table", { name: "商品一覧" })).toBeVisible();
  const token = (await page.context().cookies()).find((c) => c.name === "flow")?.value;
  const api = await request.get("http://backend:8080/api/products", {
    headers: { Authorization: "Bearer " + token },
  });
  expect(api.ok()).toBeTruthy();
  const products = await api.json();
  expect(products).toHaveLength(5);
  await page.goto("http://frontend:3000");
  await expect(page.getByRole("heading", { name: "商品マスタ" })).toBeVisible();
  const table = page.getByRole("table", { name: "商品一覧" });
  const rows = table.locator("tbody tr");
  await expect(rows).toHaveCount(5);
  for (const [i, product] of products.entries()) {
    await expect(rows.nth(i).getByRole("cell")).toHaveText([
      product.sku,
      product.name,
      product.serialized ? "個品管理" : "数量管理",
    ]);
  }
  await expect(table.getByText("個品管理", { exact: true })).toHaveCount(3);
  await page.reload();
  await expect(rows).toHaveCount(5);
  await expect(page.getByRole("main").getByRole("alert")).toHaveCount(0);
});
