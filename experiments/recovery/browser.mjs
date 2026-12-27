import assert from "node:assert/strict";
import { chromium } from "@playwright/test";

const [mode] = process.argv.slice(2);
const payment = JSON.parse(await new Response(process.stdin).text());
let receipt;
const base = "http://frontend:3000";
const browser = await chromium.launch();

async function open(name) {
  const page = await browser.newPage();
  await page.goto(base);
  await page.getByRole("link", { name: "ログイン" }).click();
  await page.locator("#username").fill(name);
  await page.locator("#password").fill(process.env["LOGIN_" + name.toUpperCase()]);
  await page.locator("#kc-login").click();
  await page.getByRole("table", { name: "商品一覧" }).waitFor();
  return page;
}

async function post(page, login, path, input, status = 200) {
  const result = await page.evaluate(
    async (data) => {
      const response = await fetch("/logistics/operations", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(data),
      });
      return { status: response.status, body: response.ok ? await response.json() : null };
    },
    { login, path, input },
  );
  assert.equal(result.status, status, path + " " + login);
  return result.body;
}

async function checkYear(page) {
  await page.goto(base + "/accounting/reports?year=2024");
  await page.getByRole("heading", { name: /繰越完了/ }).waitFor();
  assert.deepEqual(
    await page.locator("table").first().locator("tbody tr td:last-child").allTextContents(),
    Array(6).fill("0"),
  );
  await page.locator("summary").click();
  assert.equal(await page.locator("details tbody tr").count(), 108);
}

async function balance(page, amount) {
  await page.goto(base + "/accounting");
  const item = page.getByRole("article", { name: "GR-LAB2", exact: true });
  assert.match(await item.innerText(), new RegExp("残 " + amount + " 円"));
}

try {
  assert.equal(payment.action, "PAY");
  let books = await open("accounting");
  if (mode === "prepare") {
    let admin = await open("admin");
    for (let i = 2; i <= 12; i++) {
      if (i === 8) {
        books = await open("accounting");
        admin = await open("admin");
      }
      const month = "2024-" + String(i).padStart(2, "0");
      await post(books, "accounting", "closing", { month, action: "RUN" });
      await post(admin, "admin", "closing", { month, action: "CLOSE" });
    }
    await post(books, "accounting", "accounting/annual", { year: 2024 });
    await checkYear(books);
    await balance(books, "3,000");
  } else if (mode === "pay" || mode === "replay") {
    assert.ok(payment.key);
    const first = await post(books, "accounting", "accounting", payment);
    assert.equal(first.amount, 1000);
    receipt = first;
    if (mode === "replay") {
      assert.deepEqual(await post(books, "accounting", "accounting", payment), first);
      await balance(books, "2,000");
      await checkYear(books);
    }
  } else {
    assert.equal(mode, "restored");
    const warehouse = await open("warehouse");
    await post(warehouse, "warehouse", "accounting", payment, 403);
    await balance(books, "3,000");
    await checkYear(books);
  }
  console.log(JSON.stringify({ phase: mode, payment: receipt }));
} finally {
  await browser.close();
}
