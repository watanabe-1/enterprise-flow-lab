import { expect, test, type Browser } from "@playwright/test";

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

async function exercisePurchase(browser: Browser, sku: string) {
  async function open(login: string, password: string) {
    const page = await browser.newPage();
    page.setDefaultTimeout(15000);
    await page.goto("http://frontend:3000");
    await page.getByRole("link", { name: "ログイン" }).click();
    await page.locator("#username").fill(login);
    await page.locator("#password").fill(password);
    await page.locator("#kc-login").click();
    await page
      .getByRole("link", {
        name: ["warehouse", "sales"].includes(login) ? "入出庫と在庫" : "発注申請",
      })
      .click();
    return page;
  }
  const applicant = await open("purchasing", process.env.LOGIN_PURCHASING!);
  const stale = await applicant.evaluate(
    async () =>
      (
        await fetch("/requests/operations", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ action: "history", number: "PO-1", expectedLogin: "approver" }),
        })
      ).status,
  );
  expect(stale).toBe(403);
  await applicant.getByRole("combobox").selectOption(sku);
  await applicant.getByRole("spinbutton").fill("10");
  await applicant.route(
    "**/requests/operations",
    async (route) => {
      const response = await route.fetch();
      expect(response.status()).toBe(201);
      await route.abort();
    },
    { times: 1 },
  );
  await applicant.getByRole("button", { name: "申請する" }).click();
  await expect(applicant.getByRole("main").getByRole("alert")).toContainText("通信");
  await applicant.reload();
  await applicant.getByRole("button", { name: "同じ依頼を再送" }).click();
  await expect(applicant.getByRole("status")).toContainText("受付済み申請");
  const row = applicant.getByRole("row").filter({ hasText: sku });
  await expect(row).toHaveCount(1);
  await expect(row.getByRole("button", { name: "承認" })).toHaveCount(0);
  const number = await row.locator("code").innerText();
  const approver = await open("approver", process.env.LOGIN_APPROVER!);
  const target = approver.getByRole("row").filter({ hasText: sku });
  await expect(target.locator("code")).toHaveText(number);
  approver.once("dialog", (dialog) => dialog.accept());
  await target.getByRole("button", { name: "承認" }).click();
  await expect(target).toContainText("承認済み");
  await target.getByRole("button", { name: "履歴" }).click();
  const events = approver.getByRole("region", { name: "操作履歴" }).locator("li");
  await expect(events).toHaveText([/承認待ち.*purchasing/, /承認済み.*approver/]);
  await approver.close();
  await applicant.reload();
  await expect(row).toContainText("承認済み");
  await applicant.goto("http://frontend:3000/logistics");
  await applicant.getByLabel("申請番号").selectOption(number);
  await applicant.getByRole("button", { name: "発注確定" }).click();
  await expect(applicant.getByRole("status")).toContainText("発注済み");
  await applicant.close();
  const warehouse = await open("warehouse", process.env.LOGIN_WAREHOUSE!);
  const sales = await open("sales", process.env.LOGIN_SALES!);
  const denied = await sales.evaluate(
    async (ref) =>
      (
        await fetch("/logistics/operations", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            login: "sales",
            path: "logistics",
            input: {
              action: "RECEIVE",
              ref,
              quantity: 1,
              key: "10000000-0000-4000-8000-000000000000",
            },
          }),
        })
      ).status,
    number,
  );
  expect(denied).toBe(403);
  const doc = (page: typeof sales, no: string) =>
    page.getByRole("article", { name: no, exact: true });
  const receipt = async (qty: number) => {
    const po = doc(warehouse, number);
    await po.getByLabel("数量").fill(String(qty));
    await po.getByRole("button", { name: "入荷" }).click();
    if (qty === 6) {
      await expect(warehouse.getByRole("main").getByRole("alert")).toContainText("通信結果");
      await warehouse.reload();
      await expect(po).toContainText("未入荷 10");
      await expect(stock).toHaveCount(0);
      await warehouse.getByRole("button", { name: "同じ依頼を再送" }).click();
    }
    await expect(warehouse.getByRole("status")).toContainText("未検収");
    const no = (await warehouse.getByRole("status").innerText()).split("　")[0];
    const gr = doc(warehouse, no);
    await gr.getByRole("button", { name: "検収合格" }).click();
    await gr.getByRole("button", { name: "格納" }).click();
    await expect(gr).toContainText("格納済み");
  };
  const stock = warehouse
    .getByRole("table", { name: "在庫残高" })
    .getByRole("row")
    .filter({ hasText: sku });
  const check = async (physical: number, held: number, free: number) => {
    await expect(stock.getByRole("cell")).toHaveText([
      "E01 / A-01",
      sku,
      String(physical),
      "0",
      "0",
      String(held),
      String(free),
    ]);
  };
  await receipt(6);
  await check(6, 0, 6);
  await receipt(4);
  await check(10, 0, 10);
  const sell = async (qty: number) => {
    await sales.locator('select[name="sku"]').selectOption(sku);
    await sales.locator('input[name="quantity"]').fill(String(qty));
    await sales.getByRole("button", { name: "受注登録" }).click();
    await expect(sales.getByRole("status")).toContainText("受注済み");
    const no = (await sales.getByRole("status").innerText()).split("　")[0];
    await expect(doc(sales, no)).toContainText("受注済み");
    return no;
  };
  const first = await sell(9);
  await doc(sales, first).getByRole("button", { name: "引当" }).click();
  await expect(doc(sales, first)).toContainText("引当済み");
  const ship = async (no: string) => {
    await warehouse.reload();
    const order = doc(warehouse, no);
    await order.getByRole("button", { name: "ピッキング" }).click();
    await order.getByRole("button", { name: "梱包" }).click();
    warehouse.once("dialog", (dialog) => dialog.accept());
    await order.getByRole("button", { name: "出荷確定" }).click();
    await expect(order).toContainText("出荷済み");
  };
  await ship(first);
  await check(1, 0, 1);
  const a = await sell(1),
    b = await sell(1);
  const other = await open("sales", process.env.LOGIN_SALES!);
  await Promise.all([
    doc(sales, a).getByRole("button", { name: "引当" }).click(),
    doc(other, b).getByRole("button", { name: "引当" }).click(),
  ]);
  await expect(doc(sales, a)).toContainText(/引当済み|在庫不足/);
  await expect(doc(other, b)).toContainText(/引当済み|在庫不足/);
  const won = (await doc(sales, a).innerText()).includes("引当済み");
  await expect(doc(other, b)).toContainText(won ? "在庫不足" : "引当済み");
  await warehouse.reload();
  await check(1, 1, 0);
  await ship(won ? a : b);
  await check(0, 0, 0);
  await expect(warehouse.getByRole("table", { name: "操作履歴" })).toContainText("出荷確定");
  await Promise.all([warehouse.close(), sales.close(), other.close()]);
}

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
  await button("ログアウト").click();
  await expect(page.getByRole("link", { name: "ログイン" })).toBeVisible();
});
