import { afterAll, afterEach, expect, spyOn, test } from "bun:test";
import { renderToStaticMarkup } from "react-dom/server";
import Catalog from "../app/catalog";

const fetchMock = spyOn(globalThis, "fetch");
const errorMock = spyOn(console, "error").mockImplementation(() => {});

afterAll(() => {
  fetchMock.mockRestore();
  errorMock.mockRestore();
});

afterEach(() => {
  fetchMock.mockClear();
  errorMock.mockClear();
});

async function renderCatalog(response) {
  fetchMock.mockImplementationOnce(response);
  const html = renderToStaticMarkup(await Catalog({ token: "test-only" }));
  expect(html).not.toContain("test-only");
  expect(fetchMock).toHaveBeenCalledTimes(1);
  return html;
}

test("an empty catalog keeps the table and shows zero", async () => {
  const html = await renderCatalog(() => Response.json([]));
  expect(html).toContain("登録された商品はありません");
  expect(html).toContain("0 件");
  expect(html).not.toContain('role="alert"');
});

test("a server error is not an empty list", async () => {
  const html = await renderCatalog(() => new Response(null, { status: 503 }));
  expect(html).toContain('role="alert"');
  expect(html).not.toContain("登録された商品はありません");
  expect(errorMock).toHaveBeenCalled();
});

test("a timeout prompts a retry without a table", async () => {
  const html = await renderCatalog(() =>
    Promise.reject(new DOMException("Timeout", "TimeoutError")),
  );
  expect(html).toContain("再読み込み");
  expect(html).not.toContain("<table");
});

test("both tracking kinds render and the name is escaped", async () => {
  const html = await renderCatalog(() =>
    Response.json([
      { sku: "A", name: "A&B", serialized: true },
      { sku: "B", name: "Hub", serialized: false },
    ]),
  );
  expect(html).toContain("A&amp;B");
  expect(html).toContain("個品管理");
  expect(html).toContain("数量管理");
});
