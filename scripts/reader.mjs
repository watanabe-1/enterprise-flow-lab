import { readFileSync } from "node:fs";
import { parseEnv } from "node:util";

export async function reader() {
  const secret = parseEnv(readFileSync(".env.verify", "utf8")).VERIFY_WAREHOUSE;
  const response = await fetch(
    (process.env.KEYCLOAK_INTERNAL ?? "http://127.0.0.1:" + (process.env.AUTH_PORT ?? 8180)) +
      "/realms/flow/protocol/openid-connect/token",
    {
      method: "POST",
      body: new URLSearchParams({
        client_id: "verify-warehouse",
        grant_type: "client_credentials",
        client_secret: secret,
      }),
      signal: AbortSignal.timeout(8000),
    },
  );
  if (!response.ok) throw Error("Unable to authenticate warehouse fixture");
  return (await response.json()).access_token;
}
