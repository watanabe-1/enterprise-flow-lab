import { expect, type Page } from "@playwright/test";

export type OpenPage = (login: string, password: string) => Promise<Page>;

export async function approvePurchase(open: OpenPage, sku: string, priced: boolean) {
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
  return number;
}
