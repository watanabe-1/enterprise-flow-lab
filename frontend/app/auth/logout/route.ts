import { NextRequest, NextResponse } from "next/server";
export async function POST(request: NextRequest) {
  if (request.headers.get("origin") !== process.env.WEB_ORIGIN)
    return new Response(null, { status: 403 });
  const response = NextResponse.redirect(new URL("/", process.env.WEB_ORIGIN!), 303);
  response.cookies.delete("flow");
  return response;
}
