import { readFileSync } from "node:fs";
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
// The first receipt fails at history insertion. A sequence advances even on rollback.
const probe = "probe_" + id.slice(4).toLowerCase();
sql(
  `BEGIN; CREATE SEQUENCE ${probe}; ALTER TABLE logistics_event ADD CONSTRAINT ${probe} CHECK (CASE WHEN sku=:'sku' AND action='RECEIVE' THEN nextval('${probe}')>1 ELSE true END); COMMIT;`,
);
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
  assert.equal(
    sql(
      "SELECT count(*) FROM purchase_request WHERE sku=:'sku' AND state='APPROVED' AND quantity=10;",
    ),
    "1",
  );
  assert.equal(
    sql("SELECT string_agg(current_state,',' ORDER BY id) FROM purchase_event WHERE sku=:'sku';"),
    "PENDING,APPROVED",
  );
  assert.equal(
    sql("SELECT count(*) FROM logistics_doc WHERE sku=:'sku' AND kind='SHIPMENT';"),
    "2",
  );
  assert.equal(sql("SELECT count(*) FROM logistics_doc WHERE sku=:'sku' AND state='HOLD';"), "1");
  assert.equal(
    sql(
      "SELECT sum(waiting),sum(isolated),sum(available),sum(reserved) FROM logistics_event WHERE sku=:'sku';",
    ),
    "0|0|0|0",
  );
  assert.equal(
    sql("SELECT waiting,isolated,available,reserved FROM inventory_balance WHERE sku=:'sku';"),
    "0|0|0|0",
  );
  // Reconstruct each step independently from the immutable deltas, including held orders.
  const timeline = sql(`
    SELECT action,
      sum(waiting) OVER w, sum(isolated) OVER w, sum(available) OVER w, sum(reserved) OVER w
    FROM logistics_event WHERE sku=:'sku'
    WINDOW w AS (ORDER BY id ROWS UNBOUNDED PRECEDING)
    ORDER BY id;
  `);
  assert.deepEqual(timeline.split(/\r?\n/), [
    "ORDER|0|0|0|0",
    "RECEIVE|6|0|0|0",
    "ACCEPT|6|0|0|0",
    "STORE|0|0|6|0",
    "RECEIVE|4|0|6|0",
    "ACCEPT|4|0|6|0",
    "STORE|0|0|10|0",
    "SALE|0|0|10|0",
    "RESERVE|0|0|1|9",
    "PICK|0|0|1|9",
    "PACK|0|0|1|9",
    "SHIP|0|0|1|0",
    "SALE|0|0|1|0",
    "SALE|0|0|1|0",
    "RESERVE|0|0|0|1",
    "RESERVE|0|0|0|1",
    "PICK|0|0|0|1",
    "PACK|0|0|0|1",
    "SHIP|0|0|0|0",
  ]);
  assert.equal(
    sql(
      "SELECT count(*) FROM logistics_event WHERE sku=:'sku' AND business_date <> (occurred_at AT TIME ZONE 'Asia/Tokyo')::date;",
    ),
    "0",
  );
  assert.equal(sql(readFileSync(new URL("./inventory-check.sql", import.meta.url), "utf8")), "");
  console.log(
    "Verified browser approval, split receipts, concurrent reservations, two shipments and ledger reconciliation",
  );
} finally {
  sql(
    `BEGIN; ALTER TABLE logistics_event DROP CONSTRAINT ${probe}; DROP SEQUENCE ${probe}; DELETE FROM logistics_event WHERE sku=:'sku'; DELETE FROM logistics_doc WHERE sku=:'sku'; DELETE FROM inventory_balance WHERE sku=:'sku'; DELETE FROM purchase_event WHERE sku=:'sku'; DELETE FROM purchase_request WHERE sku=:'sku'; DELETE FROM product_audit WHERE sku=:'sku'; DELETE FROM product WHERE sku=:'sku'; COMMIT;`,
  );
}
