import { NextRequest } from "next/server";

export async function POST(request: NextRequest) {
  if (request.headers.get("origin") !== process.env.WEB_ORIGIN)
    return new Response(null, { status: 403 });
  const token = request.cookies.get("flow")?.value;
  if (!token) return new Response(null, { status: 401 });
  const data = await request.json().catch(() => null);
  if (!data || !["submit", "approve", "history"].includes(data.action))
    return new Response(null, { status: 400 });
  const { action, number } = data;
  if (action !== "submit" && (typeof number !== "string" || !/^PO-[1-9][0-9]*$/.test(number)))
    return new Response(null, { status: 400 });
  const suffix = action === "submit" ? "" : "/" + number + "/" + action;
  const base = process.env.API_URL ?? "http://localhost:8080";
  // A different tab may have changed the signed-in account since this page loaded.
  const current = await fetch(base + "/api/me", {
    headers: { Authorization: "Bearer " + token },
    cache: "no-store",
    redirect: "error",
    signal: AbortSignal.timeout(4000),
  });
  if (!current.ok) return new Response(null, { status: current.status === 401 ? 401 : 502 });
  const identity = await current.json();
  if (!identity.purchasing || !data.expectedLogin || identity.login !== data.expectedLogin)
    return new Response(null, { status: 403 });
  const response = await fetch(base + "/api/purchase-requests" + suffix, {
    headers: { "Content-Type": "application/json", Authorization: "Bearer " + token },
    method: action === "history" ? "GET" : "POST",
    cache: "no-store",
    redirect: "error",
    body: action === "submit" ? JSON.stringify(data.input) : undefined,
    signal: AbortSignal.timeout(8000),
  });
  if (response.status >= 500) return new Response(null, { status: 502 });
  return new Response(response.body, {
    status: response.status,
    headers: { "Content-Type": "application/json", "Cache-Control": "no-store" },
  });
}
