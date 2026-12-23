import { NextRequest } from "next/server";

export async function POST(request: NextRequest) {
  if (request.headers.get("origin") !== process.env.WEB_ORIGIN)
    return new Response(null, { status: 403 });
  const token = request.cookies.get("flow")?.value;
  if (!token) return new Response(null, { status: 401 });
  const data = await request.json().catch(() => null);
  if (
    !data ||
    typeof data.sku !== "string" ||
    !/^[A-Z0-9]+(-[A-Z0-9]+)*$/.test(data.sku) ||
    data.sku.length > 32 ||
    !["rename", "create", "retire"].includes(data.action)
  )
    return new Response(null, { status: 400 });
  const { action, sku, input } = data;
  const suffix = action === "create" ? "" : "/" + sku + (action === "retire" ? "/retire" : "");
  const api = process.env.API_URL ?? "http://localhost:8080";
  const result = await fetch(api + "/api/products" + suffix, {
    method: action === "rename" ? "PATCH" : "POST",
    headers: { "Content-Type": "application/json", Authorization: "Bearer " + token },
    body: JSON.stringify(input),
    cache: "no-store",
    redirect: "error",
    signal: AbortSignal.timeout(8000),
  });
  if (result.status >= 500) return new Response(null, { status: 502 });
  return new Response(result.body, {
    status: result.status,
    headers: { "Content-Type": "application/json", "Cache-Control": "no-store" },
  });
}
