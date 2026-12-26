import { NextRequest } from "next/server";
export async function GET(req: NextRequest) {
  const token = req.cookies.get("flow")?.value;
  if (!token) return new Response(null, { status: 401 });
  const month = req.nextUrl.searchParams.get("month");
  if (!month || !/^\d{4}-(0[1-9]|1[0-2])$/.test(month)) return new Response(null, { status: 400 });
  const res = await fetch(
    (process.env.API_URL ?? "http://localhost:8080") + "/api/closing/" + month + "/csv",
    {
      headers: { Authorization: "Bearer " + token },
      redirect: "error",
      cache: "no-store",
      signal: AbortSignal.timeout(10000),
    },
  ).catch(() => null);
  if (!res?.ok)
    return new Response("確定結果と権限を確認してください。", { status: res?.status ?? 502 });
  return new Response(res.body, {
    headers: {
      "Content-Type": "text/csv; charset=utf-8",
      "Cache-Control": "no-store",
      "Content-Disposition": "attachment; filename=closing-" + month + ".csv",
    },
  });
}
