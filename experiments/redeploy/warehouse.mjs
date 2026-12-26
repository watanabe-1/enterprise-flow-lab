import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { kubectl } from "./cluster.mjs";
import { verifyHttp, verifyState } from "./check.mjs";

export function snapshot() {
  const sql = readFileSync(new URL("snapshot.sql", import.meta.url), "utf8");
  return JSON.parse(
    kubectl(
      [
        "exec",
        "-i",
        "deployment/db",
        "--",
        "psql",
        "-XqAt",
        "-v",
        "ON_ERROR_STOP=1",
        "-U",
        "flow",
        "-d",
        "flow",
      ],
      sql,
    ),
  );
}

export async function token() {
  const encoded = kubectl([
    "get",
    "secret",
    "realm-credentials",
    "-o",
    "jsonpath={.data.VERIFY_WAREHOUSE}",
  ]);
  const response = await fetch("http://127.0.0.1:38180/realms/flow/protocol/openid-connect/token", {
    headers: { connection: "close" },
    method: "POST",
    redirect: "error",
    signal: AbortSignal.timeout(10000),
    body: new URLSearchParams({
      client_id: "verify-warehouse",
      grant_type: "client_credentials",
      client_secret: Buffer.from(encoded, "base64").toString(),
    }),
  });
  assert.equal(response.status, 200, "倉庫の再認証に失敗");
  return (await response.json()).access_token;
}

export async function check(before) {
  const state = snapshot();
  verifyState(before, state);
  await verifyHttp(state.products, await token(), 38080, 33000);
  verifyState(before, snapshot());
  console.log(
    "SQL/API/HTML 5 products, 401/403,",
    Object.keys(state.tables).length,
    "tables unchanged",
  );
}
