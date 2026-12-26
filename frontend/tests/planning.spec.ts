import { test, expect } from "@playwright/test";

test("基準日と納入条件を変えて提案と粗利の権限を照合する", async ({ browser }) => {
  test.setTimeout(120000);
  async function login(role: string, password: string) {
    const page = await browser.newPage();
    await page.goto("http://frontend:3000");
    await page.getByRole("link", { name: "ログイン" }).click();
    await page.locator("#username").fill(role);
    await page.locator("#password").fill(password);
    await page.locator("#kc-login").click();
    await page.getByRole("link", { name: role === "accounting" ? "粗利KPI" : "補充判断" }).click();
    return page;
  }
  const buyer = await login("purchasing", process.env.LOGIN_PURCHASING!);
  await buyer.getByLabel("基準日").fill("2024-04-28");
  await buyer.getByRole("button", { name: "再計算" }).click();
  const line = buyer.getByRole("row").filter({ hasText: "PLAN-LAB" });
  await expect(line.getByRole("cell")).toHaveText([
    "E01",
    "PLAN-LAB",
    "補充候補",
    "12",
    "8",
    "20",
    "14",
  ]);
  await expect(buyer.getByRole("columnheader", { name: /粗利/ })).toHaveCount(0);
  await buyer.getByRole("link", { name: "PLAN-LAB" }).click();
  await expect(buyer.getByText(/納期未確認の発注残/)).toBeVisible();
  await expect(buyer.getByText(/期間回転率 1.40回/)).toBeVisible();
  await expect(buyer.getByText(/予測 14個.*実績 0個/)).toBeVisible();
  await expect(buyer.getByRole("img", { name: /日末在庫/ })).toBeVisible();
  await buyer.getByText("日別明細を表示").click();
  await expect(buyer.getByRole("table", { name: "日別明細" }).locator("tbody tr")).toHaveCount(28);
  await buyer.getByLabel("納入日数").fill("6");
  await buyer.getByRole("button", { name: "再計算" }).click();
  await expect(line.getByRole("cell")).toHaveText([
    "E01",
    "PLAN-LAB",
    "見送り",
    "12",
    "8",
    "18",
    "0",
  ]);
  await buyer.reload();
  await expect(buyer.getByText(/発注点を上回る/)).toBeVisible();
  const admin = await login("admin", process.env.LOGIN_ADMIN!);
  await admin.goto("http://frontend:3000/planning?asOf=2024-02-28&lead=14");
  await expect(
    admin.getByRole("table", { name: "倉庫・SKU別集計" }).locator("tbody tr"),
  ).toHaveCount(1);
  await expect(
    admin.getByRole("row").filter({ hasText: "CLOSE-LAB" }).getByRole("cell"),
  ).toHaveText(["E01", "CLOSE-LAB", "補充候補", "4", "0", "4", "2"]);
  await expect(admin.getByRole("columnheader", { name: /粗利/ })).toHaveCount(0);
  const accounting = await login("accounting", process.env.LOGIN_ACCOUNTING!);
  await accounting.goto("http://frontend:3000/planning?asOf=2024-02-28");
  await expect(
    accounting.getByRole("row").filter({ hasText: "CLOSE-LAB" }).getByRole("cell"),
  ).toHaveText(["E01", "CLOSE-LAB", "3,000"]);
  await expect(accounting.getByLabel("納入日数")).toHaveCount(0);
  await accounting.goto("http://frontend:3000/planning?asOf=2024-04-28");
  await expect(accounting.getByRole("row").filter({ hasText: "PLAN-LAB" })).toContainText(
    "対象仕訳なし",
  );
});
