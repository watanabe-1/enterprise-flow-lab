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
  await expect(page.getByText("参照専用")).toBeVisible();
  await expect(page.getByRole("button", { name: "＋ 商品を登録" })).toHaveCount(0);
  await page.getByRole("button", { name: "AC-001" }).click();
  await expect(page.getByRole("button", { name: "名称を変更" })).toHaveCount(0);
  await page.keyboard.press("Escape");
  for (const [i, product] of products.entries()) {
    await expect(rows.nth(i).getByRole("cell")).toHaveText([
      product.sku,
      product.name,
      product.serialized ? "個品管理" : "数量管理",
      "有効",
    ]);
  }
  await expect(table.getByText("個品管理", { exact: true })).toHaveCount(3);
  await page.reload();
  await expect(rows).toHaveCount(5);
  await expect(page.getByRole("main").getByRole("alert")).toHaveCount(0);
});

test("管理者が商品を登録・検索・変更・廃止し、廃止品を参照する", async ({ page }) => {
  const sku = process.env.E2E_SKU!;
  expect(sku).toMatch(/^E2E-[A-F0-9]{20}$/);
  await page.goto("http://frontend:3000");
  await page.getByRole("link", { name: "ログイン" }).click();
  await page.locator("#username").fill("admin");
  await page.locator("#password").fill(process.env.LOGIN_ADMIN!);
  await page.locator("#kc-login").click();
  const button = (name: string) => page.getByRole("button", { name, exact: true });
  const dialog = page.getByRole("dialog");
  const input = dialog.getByLabel("SKU");
  const name = dialog.getByLabel("商品名");
  const search = page.getByRole("searchbox");
  await button("＋ 商品を登録").click();
  await input.fill("A--B");
  await name.fill("USBケーブル");
  await dialog.getByLabel("管理方法").selectOption("bulk");
  await button("登録する").click();
  await expect(dialog.getByRole("alert")).toContainText("ハイフン");
  await expect(name).toHaveValue("USBケーブル");
  await input.fill("AC-001");
  await button("登録する").click();
  await expect(dialog.getByRole("alert")).toContainText("使用済み");
  await expect(name).toHaveValue("USBケーブル");
  await input.fill(sku);
  await button("登録する").dblclick();
  await expect(dialog).toBeHidden();
  await page.reload();
  await search.fill(sku.toLowerCase());
  await expect(page.locator("tbody tr")).toHaveCount(1);
  await button(sku).press("Enter");
  await expect(dialog).toContainText("数量管理");
  await button("名称を変更").click();
  await name.fill("USBケーブル 黒");
  await button("変更を保存").click();
  await expect(dialog).toBeHidden();
  await search.fill("USBケーブル 黒");
  await expect(button(sku)).toBeVisible();
  await button(sku).click();
  await button("廃止する").click();
  await button("廃止を確定").click();
  await expect(dialog).toBeHidden();
  await expect(button(sku)).toHaveCount(0);
  await page.reload();
  await search.fill(sku);
  await expect(page.getByText("条件に一致する商品はありません。")).toBeVisible();
  await page.getByLabel("廃止品を含める").check();
  await button(sku).click();
  await expect(dialog).toContainText("廃止");
  await expect(button("名称を変更")).toHaveCount(0);
  await dialog.press("Escape");
  await button("ログアウト").click();
  await expect(page.getByRole("link", { name: "ログイン" })).toBeVisible();
});
