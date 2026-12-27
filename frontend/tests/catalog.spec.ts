import { randomUUID } from "node:crypto";
import { expect, test } from "@playwright/test";
import { exercisePurchase } from "./fulfillment";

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
  await page.getByRole("link", { name: "固定資産" }).click();
  await expect(page.getByRole("button", { name: "自社利用に振り替える" })).toBeVisible();
  await expect(page.getByRole("button", { name: "使用を開始する" })).toHaveCount(0);
  await page.getByRole("link", { name: "商品マスタ" }).click();
  await page.getByRole("link", { name: "輸入・生産原価" }).click();
  await expect(page.getByRole("button", { name: "完成を記録" })).toBeVisible();
  await expect(page.getByRole("button", { name: "外貨で支払う" })).toHaveCount(0);
  const denied = await page.evaluate(
    async (key) =>
      (
        await fetch("/logistics/operations", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            login: "warehouse",
            path: "production",
            input: { action: "PAY_USD", key, receipt: "GR-X", rate: "145" },
          }),
        })
      ).status,
    randomUUID(),
  );
  expect(denied).toBe(403);
  await expect(page.getByRole("button", { name: "外注先へ材料を支給" })).toBeVisible();
  await expect(page.getByRole("button", { name: "外注完成分を検収" })).toBeVisible();
  // The expired browser session must not turn a retry into a new order.
  await page.context().clearCookies({ name: "flow" });
  const operation = () => page.waitForResponse((r) => r.url().endsWith("/logistics/operations"));
  const expired = operation();
  await page.getByLabel("製造指図番号").first().fill("MO-MISSING");
  page.once("dialog", (d) => d.accept());
  await page.getByRole("button", { name: "製造に着手" }).click();
  const first = await expired;
  expect(first.status()).toBe(401);
  await expect(page.getByRole("status")).toContainText("別タブ");
  const opened = page.context().waitForEvent("page");
  await page.getByRole("link", { name: "別タブで再ログイン" }).click();
  const tab = await opened;
  await tab.locator("#password").waitFor();
  if (await tab.locator("#username").isVisible()) await tab.locator("#username").fill("warehouse");
  else await expect(tab.locator("#kc-attempted-username")).toHaveValue("warehouse");
  await tab.locator("#password").fill(process.env.LOGIN_WAREHOUSE!);
  await tab.locator("#kc-login").click();
  await expect(tab.getByRole("table", { name: "商品一覧" })).toBeVisible();
  await tab.close();
  await page.reload();
  const resent = operation();
  await page.getByRole("button", { name: "同じ依頼を再送" }).click();
  const second = await resent;
  expect(second.status()).toBe(409);
  expect(second.request().postDataJSON()).toEqual(first.request().postDataJSON());
});

test("商品を登録・変更し、申請の再送・別人承認・履歴確認後に廃止する", async ({
  page,
  browser,
}) => {
  test.setTimeout(150000);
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
  await exercisePurchase(browser, sku);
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
  const bookSku = "JPY-" + sku.slice(4);
  await button("＋ 商品を登録").click();
  await input.fill(bookSku);
  await name.fill("会計実習用ケーブル");
  await dialog.getByLabel("管理方法").selectOption("bulk");
  await button("登録する").click();
  await expect(dialog).toBeHidden();
  await exercisePurchase(browser, bookSku, true);
  await button("ログアウト").click();
  await expect(page.getByRole("link", { name: "ログイン" })).toBeVisible();
});
