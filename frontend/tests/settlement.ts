import { expect, type Page } from "@playwright/test";

export async function verifySettlement(books: Page, sku: string) {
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
  const sale = journal
    .locator("tbody tr")
    .filter({ has: books.getByRole("cell", { name: "売上", exact: true }) });
  const posted = (await sale.locator("td").first().innerText()).match(/\d{4}-\d{2}/)?.[0];
  expect(posted).toBeTruthy();
  await books.getByRole("combobox", { name: "科目" }).selectOption("BANK");
  await expect(journal.locator("tbody tr")).toHaveCount(3);
  await books.goto(new URL("/budgets?month=" + posted, books.url()).href);
  const sales = books
    .getByRole("article")
    .filter({ has: books.getByText("売上", { exact: true }) });
  await expect(sales).toContainText("実績 9,000 円");
  await sales.locator("summary").click();
  await expect(sales).toContainText("借方 売掛金 ／ 貸方 売上");
  await books.getByRole("link", { name: "翌月の予算" }).click();
  await expect(books.getByRole("button", { name: /の予算を確定/ })).toBeVisible();
}
