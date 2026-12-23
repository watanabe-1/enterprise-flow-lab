import { NextRequest, NextResponse } from "next/server";

export async function GET(request: NextRequest) {
  const params = request.nextUrl.searchParams;
  const [state, verifier] = (request.cookies.get("flow_login")?.value ?? "").split(".");
  const code = params.get("code");
  if (!code || !state || !verifier || params.get("state") !== state)
    return new Response("ログインをやり直してください", { status: 400 });
  const token = await fetch(
    process.env.KEYCLOAK_INTERNAL + "/realms/flow/protocol/openid-connect/token",
    {
      method: "POST",
      cache: "no-store",
      signal: AbortSignal.timeout(8000),
      body: new URLSearchParams({
        grant_type: "authorization_code",
        client_id: "web",
        code,
        code_verifier: verifier,
        redirect_uri: process.env.WEB_ORIGIN + "/auth/callback",
      }),
    },
  );
  if (!token.ok) return new Response("認証できませんでした", { status: 401 });
  const data = await token.json();
  const response = NextResponse.redirect(new URL("/", process.env.WEB_ORIGIN!));
  response.headers.set("Referrer-Policy", "no-referrer");
  response.cookies.set("flow_login", "", { path: "/auth", maxAge: 0 });
  response.cookies.set("flow", data.access_token, {
    path: "/",
    httpOnly: true,
    sameSite: "lax",
    maxAge: data.expires_in,
  });
  return response;
}
