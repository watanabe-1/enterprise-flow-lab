import { randomBytes, createHash } from "node:crypto";
import { NextResponse } from "next/server";

export async function GET() {
  const state = randomBytes(32).toString("base64url");
  const verifier = randomBytes(32).toString("base64url");
  const url = new URL("/realms/flow/protocol/openid-connect/auth", process.env.AUTH_ORIGIN!);
  url.search = new URLSearchParams({
    client_id: "web",
    response_type: "code",
    scope: "openid",
    prompt: "login",
    state,
    redirect_uri: process.env.WEB_ORIGIN + "/auth/callback",
    code_challenge_method: "S256",
    code_challenge: createHash("sha256").update(verifier).digest("base64url"),
  }).toString();
  const response = NextResponse.redirect(url);
  response.cookies.set("flow_login", state + "." + verifier, {
    httpOnly: true,
    sameSite: "lax",
    maxAge: 300,
    path: "/auth",
  });
  return response;
}
