import { NextRequest } from "next/server";

export async function POST(request: NextRequest) {
  if (request.headers.get("origin") !== process.env.WEB_ORIGIN)
    return new Response(null, { status: 403 });
  const token = request.cookies.get("flow")?.value;
  if (!token) return new Response(null, { status: 401 });
  const data = await request.json().catch(() => null);
  if (
    !data ||
    ![
      "production",
      "assets",
      "budgets",
      "consolidation",
      "partners",
      "shelves",
      "accounting/annual",
      "logistics",
      "accounting",
      "closing",
    ].includes(data.path) ||
    !data.input
  )
    return new Response(null, { status: 400 });
  const base = (process.env.API_URL ?? "http://localhost:8080") + "/api/";
  const headers = { "Content-Type": "application/json", Authorization: "Bearer " + token };
  try {
    const current = await fetch(base + "me", {
      headers,
      redirect: "error",
      cache: "no-store",
      signal: AbortSignal.timeout(4000),
    });
    if (!current.ok) return new Response(null, { status: current.status });
    if ((await current.json()).login !== data.login) return new Response(null, { status: 403 });
    const path =
      data.path === "logistics" && data.input.action === "SCHEDULE"
        ? "delivery-dates"
        : data.path === "logistics" &&
            [
              "SHORTAGE",
              "REASSIGN",
              "SPOT",
              "CYCLE",
              "COUNT",
              "RECOUNT",
              "RESOLVE",
              "APPROVE",
            ].includes(data.input.action)
          ? "logistics/counts"
          : data.path;
    const input = { ...data.input };
    if (path === "delivery-dates") delete input.action;
    const response = await fetch(base + path, {
      method: "POST",
      headers,
      redirect: "error",
      cache: "no-store",
      body: JSON.stringify(input),
      signal: AbortSignal.timeout(10000),
    });
    if (!response.ok) return new Response(null, { status: response.status });
    return Response.json(await response.json(), { headers: { "Cache-Control": "no-store" } });
  } catch {
    return new Response(null, { status: 502 });
  }
}
