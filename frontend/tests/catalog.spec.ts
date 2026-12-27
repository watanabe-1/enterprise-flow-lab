import { randomUUID } from "node:crypto";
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

async function exercisePurchase(browser: Browser, sku: string, priced = false) {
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
        name:
          login === "accounting"
            ? "会計と決済"
            : ["warehouse", "sales", "admin"].includes(login)
              ? "入出庫と在庫"
              : "発注申請",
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
  if (priced) await applicant.getByLabel("仕入単価").fill("1000");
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
    if (qty === 6 && !priced) {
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
  await expect(doc(warehouse, number).locator("summary").filter({ hasText: "予定" })).toContainText(
    "残 4 個",
  );
  if (priced) {
    const order = doc(warehouse, number);
    const next = new Date(Date.UTC(new Date().getUTCFullYear() + 1, 1, 1));
    while (next.getUTCDay() !== 5) next.setUTCDate(next.getUTCDate() + 1);
    const due = next.toISOString().slice(0, 10);
    await order.locator("summary").filter({ hasText: "予定" }).click();
    await order.getByLabel("新しい予定日").fill(due);
    await order.getByLabel("変更理由").fill("分納日の調整");
    await order.getByRole("button", { name: "予定を変更" }).click();
    await expect(order.locator("summary").filter({ hasText: "予定" })).toContainText(due);
    await warehouse.reload();
    await expect(order.locator("summary").filter({ hasText: "予定" })).toContainText(due);
    await expect(order).toContainText("分納日の調整");
  }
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
  if (priced) await sales.getByLabel("販売単価").fill("1500");
  const first = await sell(priced ? 6 : 9);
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
  if (priced) {
    await check(4, 0, 4);
    const books = await open("accounting", process.env.LOGIN_ACCOUNTING!);
    await expect(books.getByRole("heading", { name: "会計と決済" })).toBeVisible();
    const journal = books.getByRole("table", { name: "仕訳帳" });
    await expect(journal.locator("tbody tr")).toHaveCount(4);
    const entry = (value: string) =>
      books.getByRole("article").filter({ hasText: value }).filter({ hasText: sku });
    const settle = async (
      row: ReturnType<typeof entry>,
      amount: string,
      button: string,
      abort = false,
    ) => {
      await row.getByLabel("消込額").fill(amount);
      if (abort)
        await books.route(
          "**/logistics/operations",
          async (route) => {
            expect((await route.fetch()).status()).toBe(200);
            await route.abort();
          },
          { times: 1 },
        );
      books.once("dialog", (d) => d.accept());
      await row.getByRole("button", { name: button, exact: true }).click();
      if (abort) {
        await expect(books.getByRole("main").getByRole("alert")).toContainText("処理結果");
        await books.reload();
        await books.getByRole("button", { name: "同じ依頼を再送" }).click();
      }
      await expect(books.getByRole("status")).toContainText(button + "を記録");
    };
    await settle(entry("売掛金"), "9000", "入金", true);
    await expect(entry("売掛金")).toContainText("残 0 円");
    await settle(entry("買掛金 残 6,000"), "6000", "支払");
    await expect(entry("買掛金 残 0")).toHaveCount(1);
    await settle(entry("買掛金 残 4,000"), "1000", "支払");
    await expect(entry("買掛金 残 3,000")).toHaveCount(1);
    await expect(books.getByRole("table", { name: "残高試算表" }).locator("tfoot td")).toHaveText([
      "12,000",
      "12,000",
    ]);
    await expect(books.getByRole("table", { name: "在庫評価" }).locator("tbody td")).toHaveText([
      sku,
      "4",
      "4,000",
    ]);
    await expect(books.locator(".summary section").nth(0).locator("b")).toHaveText([
      "6,000",
      "3,000",
      "3,000",
    ]);
    await expect(books.locator(".summary section").nth(1).locator("b")).toHaveText([
      "9,000",
      "3,000",
      "3,000",
    ]);
    await expect(books.locator(".summary section").nth(2).locator("b")).toHaveText([
      "9,000",
      "7,000",
      "2,000",
    ]);
    await expect(journal.locator("tbody tr")).toHaveCount(7);
    await books.getByRole("combobox", { name: "科目" }).selectOption("BANK");
    await expect(journal.locator("tbody tr")).toHaveCount(3);
    await Promise.all([books.close(), sales.close(), warehouse.close()]);
    return;
  }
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
  const admin = await open("admin", process.env.LOGIN_ADMIN!);
  const spare = "BIN-" + sku.slice(4);
  const change = async (
    page: typeof warehouse,
    login: string,
    input: Record<string, string | number>,
  ) => {
    const result = await page.evaluate(
      async (body) => {
        const response = await fetch("/logistics/operations", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(body),
        });
        return response.ok ? await response.json() : null;
      },
      { login, path: "logistics", input: { ...input, key: randomUUID() } },
    );
    expect(result).toBeTruthy();
    return result.number;
  };
  for (const cause of ["LOSS", "MISPLACED"]) {
    for (const bin of ["A-01", spare]) {
      const ref = await change(warehouse, "warehouse", {
        action: "ADJUST",
        sku,
        warehouse: "E01",
        bin,
        quantity: 1,
        reason: "棚卸実習",
      });
      await change(admin, "admin", { action: "AUTHORIZE", ref });
    }
    await sales.reload();
    const so = await sell(1);
    const sale = doc(sales, so);
    await sale.getByRole("button", { name: "引当", exact: true }).click();
    await expect(sale).toContainText("引当済み");
    await warehouse.reload();
    const source = stock.filter({ hasText: "A-01" });
    const dest = stock.filter({ hasText: spare });
    const balances = async (a: string[], b: string[]) => {
      await expect(source.getByRole("cell")).toHaveText([
        "E01 / A-01",
        sku,
        a[0],
        "0",
        "0",
        a[1],
        a[2],
      ]);
      await expect(dest.getByRole("cell")).toHaveText([
        "E01 / " + spare,
        sku,
        b[0],
        "0",
        "0",
        b[1],
        b[2],
      ]);
    };
    await balances(["1", "1", "0"], ["1", "0", "1"]);
    const order = doc(warehouse, so);
    await order.getByLabel("発見数").fill("0");
    warehouse.once("dialog", (d) => d.accept());
    if (cause === "LOSS")
      await warehouse.route(
        "**/logistics/operations",
        async (route) => {
          expect((await route.fetch()).status()).toBe(200);
          await route.abort();
        },
        { times: 1 },
      );
    await order.getByRole("button", { name: "欠品報告" }).click();
    if (cause === "LOSS") {
      await expect(warehouse.getByRole("main").getByRole("alert")).toContainText("通信結果");
      await warehouse.reload();
      await warehouse.getByRole("button", { name: "同じ依頼を再送" }).click();
    }
    await expect(warehouse.getByRole("status")).toContainText("凍結中");
    const sc = (await warehouse.getByRole("status").innerText()).split("　")[0];
    const investigation = doc(warehouse, sc);
    const frozen = ["1", "0", "0（凍結 1）"];
    await balances(frozen, ["1", "0", "1"]);
    await sales.reload();
    await expect(sales.getByRole("heading", { name: "棚卸と欠品調査" })).toHaveCount(0);
    await expect(order.getByRole("button", { name: "ピッキング" })).toHaveCount(0);
    await sale.getByLabel("代替棚と個体").selectOption({ index: 0 });
    sales.once("dialog", (d) => d.accept());
    await sale.getByRole("button", { name: "再引当", exact: true }).click();
    await expect(sale).toContainText("引当済み");
    await warehouse.reload();
    await balances(frozen, ["1", "1", "0"]);
    const measure = async (no: string, qty: string) => {
      const target = doc(warehouse, no);
      for (const name of ["初回計数", "再計数"]) {
        await expect(target.getByRole("button", { name })).toBeVisible();
        await target.getByLabel("実測数").fill(qty);
        await target.getByRole("button", { name }).click();
      }
      await expect(target).toContainText("差異あり");
    };
    await measure(sc, "0");
    if (cause === "MISPLACED") {
      const section = warehouse.locator("details").filter({ hasText: "棚卸を開始" });
      await section.locator("summary").click();
      await section.getByLabel("対象SKU").fill(sku);
      await section.getByLabel("対象棚").selectOption(spare);
      warehouse.once("dialog", (d) => d.accept());
      await section.getByRole("button", { name: "計数開始" }).click();
      await expect(warehouse.getByRole("status")).toContainText("凍結中");
      const paired = (await warehouse.getByRole("status").innerText()).split("　")[0];
      await measure(paired, "2");
      await investigation.getByLabel("原因").selectOption(cause);
      await investigation.getByLabel("移動先の調査番号").selectOption(paired);
    } else await investigation.getByLabel("原因").selectOption(cause);
    await investigation.getByLabel("確認根拠").fill("実習の再計数記録");
    await investigation.getByRole("button", { name: "承認を申請" }).click();
    await expect(investigation).toContainText("承認待ち");
    const moved = cause === "MISPLACED";
    await balances(frozen, ["1", "1", moved ? "0（凍結 0）" : "0"]);
    await admin.reload();
    admin.once("dialog", (d) => d.accept());
    await doc(admin, sc).getByRole("button", { name: "差異承認" }).click();
    await expect(doc(admin, sc)).toContainText("調査完了");
    await warehouse.reload();
    await balances(["0", "0", "0"], [moved ? "2" : "1", "1", moved ? "1" : "0"]);
    await ship(so);
    await balances(["0", "0", "0"], [moved ? "1" : "0", "0", moved ? "1" : "0"]);
  }
  await admin.close();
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
