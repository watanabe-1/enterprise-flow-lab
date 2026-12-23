import { randomBytes } from "node:crypto";
import { execFileSync } from "node:child_process";
import assert from "node:assert/strict";

if (process.env.COMPOSE_PROJECT_NAME !== "efl-quality")
  throw Error("Browser writes require the quality project");
const id = "E2E-" + randomBytes(10).toString("hex").toUpperCase();
function sql(input) {
  return execFileSync(
    "docker",
    [
      "compose",
      "exec",
      "-T",
      "db",
      "psql",
      "-X",
      "-U",
      "flow",
      "-d",
      "flow",
      "-v",
      "ON_ERROR_STOP=1",
      "-v",
      "sku=" + id,
      "-At",
    ],
    { input, encoding: "utf8" },
  ).trim();
}
assert.equal(sql("SELECT count(*) FROM product WHERE sku=:'sku';"), "0");
try {
  execFileSync("docker", ["compose", "run", "--rm", "--no-deps", "-e", "E2E_SKU=" + id, "e2e"], {
    stdio: "inherit",
  });
  assert.equal(
    sql("SELECT string_agg(operation,',' ORDER BY id) FROM product_audit WHERE sku=:'sku';"),
    "CREATE,RENAME,RETIRE",
  );
  assert.equal(
    sql("SELECT count(*) FROM product WHERE sku=:'sku' AND retired AND version=2;"),
    "1",
  );
  console.log("Verified browser changes and three audit entries");
} finally {
  sql(
    "BEGIN; DELETE FROM product_audit WHERE sku=:'sku'; DELETE FROM product WHERE sku=:'sku'; COMMIT;",
  );
}
