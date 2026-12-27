import { test, expect } from "@playwright/test";
import { readFile } from "node:fs/promises";
test("月締めの担当と確定額を照合する", async ({ browser }) => {
  test.setTimeout(90000);
  async function open(login: string, password: string) {
    const page = await browser.newPage();
    await page.goto("http://frontend:3000");
    await page.getByRole("link", { name: "ログイン" }).click();
    await page.locator("#username").fill(login);
    await page.locator("#password").fill(password);
    await page.locator("#kc-login").click();
    await page.getByRole("link", { name: "月締め" }).click();
    return page;
  }
  const p = await open("accounting", process.env.LOGIN_ACCOUNTING!);
  await p.getByRole("button", { name: "日次集計を開始" }).click();
  if (process.env.INTERRUPT === "true") {
    await expect(p.getByText("11日分")).toBeVisible();
    await p.reload();
    await p.getByRole("button", { name: "集計を再開" }).click();
  }
  await expect(p.getByText("29日分")).toBeVisible();
  await expect(p.getByText("41,000円")).toBeVisible();
  await expect(p.getByRole("table", { name: "繰越明細" })).toContainText("3,000");
  await expect(p.getByRole("button", { name: "月締めを確定" })).toHaveCount(0);
  await expect(p.getByText("確定CSVを保存")).toHaveCount(0);
  const a = await open("admin", process.env.LOGIN_ADMIN!);
  a.on("dialog", (d) => d.accept());
  await a.getByRole("button", { name: "月締めを確定" }).click();
  const download = async () => {
    await expect(a.getByText("確定CSVを保存")).toBeVisible({ timeout: 15000 });
    const file = a.waitForEvent("download");
    await a.getByText("確定CSVを保存").click();
    return readFile(await (await file).path(), "utf8");
  };
  const csv = await download();
  expect(csv.split("\r\n")).toHaveLength(40);
  expect(csv).toContain("月次,2024-02-29,AP,,0,7000,10000,-3000");
  await a.reload();
  expect(await download()).toBe(csv);
  await p.goto("http://frontend:3000/closing?month=2024-02");
  await expect(p.getByText("確定CSVを保存")).toBeVisible();
  await p.goto("http://frontend:3000/accounting/reports?month=2024-02&year=2024");
  await expect(p.getByRole("heading", { name: /請求書.*HOKA/ })).toBeVisible();
  await expect(p.locator(".statement").filter({ hasText: "HAZUKI" })).toContainText("10,000");
  await expect(p.locator(".statement").filter({ hasText: "HOKA" })).toContainText("9,000");
  await expect(p.getByRole("button", { name: "印刷・PDF保存" })).toBeVisible();
  await p.emulateMedia({ media: "print" });
  await expect(p.locator(".statement")).toHaveCount(2);
  await expect(p.getByRole("main").getByRole("alert")).toHaveCount(0);
  await expect(p.getByRole("heading", { name: /年期末と翌期首/ })).toHaveCount(0);
  await p.emulateMedia({ media: "screen" });
  await p.getByLabel("事業年度（1月〜12月）").fill("2024");
  await p.getByRole("button", { name: "決算を照合" }).click();
  await expect(p.getByRole("main").getByRole("alert")).toContainText("12月まで");
  await p.goto("http://frontend:3000/consolidation?month=2024-02");
  await expect(p.getByRole("article").filter({ hasText: "GI-LAB" })).toContainText(
    "子会社の報告なし",
  );
  await expect(p.getByRole("table", { name: "連結試算表" })).toHaveCount(0);
  await expect(p.getByRole("button", { name: /子会社報告を記録/ })).toBeVisible();
});
