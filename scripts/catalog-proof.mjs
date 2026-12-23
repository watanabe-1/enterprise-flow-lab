import assert from "node:assert/strict";
import { reader } from "./reader.mjs";
import { execFileSync } from "node:child_process";

const sql = "SELECT jsonb_agg(product ORDER BY sku) FROM product";
const db = JSON.parse(
  execFileSync(
    "docker",
    ["compose", "exec", "-T", "db", "psql", "-U", "flow", "-d", "flow", "-Atc", sql],
    { encoding: "utf8" },
  ),
);
assert.equal(db?.length, 5, "Run the fixture check against a fresh Phase 0 database");
const api = await fetch(`http://127.0.0.1:${process.env.API_PORT || 8080}/api/products`, {
  headers: { authorization: "Bearer " + (await reader()) },
});
assert.equal(api.status, 200);
assert.deepEqual(await api.json(), db);
console.log("Five SQL rows match the API");
await import("./smoke.mjs");
