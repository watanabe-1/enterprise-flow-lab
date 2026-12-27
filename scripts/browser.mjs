import { project } from "./quality-project.mjs";
import { readFileSync } from "node:fs";
import { randomBytes } from "node:crypto";
import { execFileSync } from "node:child_process";
import assert from "node:assert/strict";

if (process.env.COMPOSE_PROJECT_NAME !== project)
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
      "-v",
      "book=JPY-" + id.slice(4),
      "-At",
    ],
    { input, encoding: "utf8" },
  ).trim();
}
assert.equal(sql("SELECT count(*) FROM product WHERE sku IN (:'sku',:'book');"), "0");
// The first receipt fails at history insertion. A sequence advances even on rollback.
const spare = "BIN-" + id.slice(4);
const probe = "probe_" + id.slice(4).toLowerCase();
sql(
  `BEGIN; INSERT INTO shelf(warehouse,bin) VALUES ('E01','${spare}'); CREATE SEQUENCE ${probe}; ALTER TABLE logistics_event ADD CONSTRAINT ${probe} CHECK (CASE WHEN sku=:'sku' AND action='RECEIVE' THEN nextval('${probe}')>1 ELSE true END); COMMIT;`,
);
try {
  execFileSync("docker", ["compose", "run", "--rm", "--no-deps", "-e", "E2E_SKU=" + id, "e2e"], {
    stdio: "inherit",
  });
  // Each aggregate returns one labeled row. Keep all checks in one psql session.
  const totals = sql(`
    SELECT 'audit',string_agg(operation,',' ORDER BY id) FROM product_audit WHERE sku=:'sku';
    SELECT 'retired',count(*) FROM product WHERE sku=:'sku' AND retired AND version=2;
    SELECT 'approved',count(*) FROM purchase_request WHERE sku=:'sku' AND state='APPROVED' AND quantity=10;
    SELECT 'purchase',string_agg(current_state,',' ORDER BY id) FROM purchase_event WHERE sku=:'sku';
    SELECT 'shipments',count(*) FROM logistics_doc WHERE sku=:'sku' AND kind='SHIPMENT';
    SELECT 'holds',count(*) FROM logistics_doc WHERE sku=:'sku' AND state='HOLD';
    SELECT 'events',sum(waiting),sum(isolated),sum(available),sum(reserved) FROM logistics_event WHERE sku=:'sku';
    SELECT 'balance',sum(waiting),sum(isolated),sum(available),sum(reserved) FROM inventory_balance WHERE sku=:'sku';
    SELECT 'counts',count(*) FROM stock_count WHERE sku=:'sku' AND closed_at IS NOT NULL AND approved_by<>proposal_by;
    SELECT 'dates',count(*) FROM logistics_event WHERE sku=:'sku' AND business_date <> (occurred_at AT TIME ZONE 'Asia/Tokyo')::date;
    SELECT 'journal',count(*),sum(amount),sum(units) FROM journal WHERE sku=:'book';
  `);
  assert.deepEqual(totals.split(/\r?\n/), [
    "audit|CREATE,RENAME,RETIRE",
    "retired|1",
    "approved|1",
    "purchase|PENDING,APPROVED",
    "shipments|4",
    "holds|1",
    "events|0|0|1|0",
    "balance|0|0|1|0",
    "counts|3",
    "dates|0",
    "journal|7|41000|4",
  ]);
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
    "ADJUST|0|0|0|0",
    "AUTHORIZE|0|0|1|0",
    "ADJUST|0|0|1|0",
    "AUTHORIZE|0|0|2|0",
    "SALE|0|0|2|0",
    "RESERVE|0|0|1|1",
    "SHORTAGE|0|0|2|0",
    "REASSIGN|0|0|1|1",
    "COUNT|0|0|1|1",
    "RECOUNT|0|0|1|1",
    "RESOLVE|0|0|1|1",
    "APPROVE|0|0|0|1",
    "PICK|0|0|0|1",
    "PACK|0|0|0|1",
    "SHIP|0|0|0|0",
    "ADJUST|0|0|0|0",
    "AUTHORIZE|0|0|1|0",
    "ADJUST|0|0|1|0",
    "AUTHORIZE|0|0|2|0",
    "SALE|0|0|2|0",
    "RESERVE|0|0|1|1",
    "SHORTAGE|0|0|2|0",
    "REASSIGN|0|0|1|1",
    "COUNT|0|0|1|1",
    "RECOUNT|0|0|1|1",
    "SPOT|0|0|1|1",
    "COUNT|0|0|1|1",
    "RECOUNT|0|0|1|1",
    "PAIR|0|0|1|1",
    "RESOLVE|0|0|1|1",
    "APPROVE|0|0|0|1",
    "TRANSFER_IN|0|0|1|1",
    "PICK|0|0|1|1",
    "PACK|0|0|1|1",
    "SHIP|0|0|1|0",
  ]);
  assert.equal(sql(readFileSync(new URL("./inventory-check.sql", import.meta.url), "utf8")), "");
  const checks = readFileSync(new URL("./accounting-check.sql", import.meta.url), "utf8");
  assert.equal(sql(checks), "");
  assert.match(
    sql(
      `BEGIN;UPDATE journal SET amount=amount+1 WHERE sku=:'book' AND kind='COLLECT';\n${checks}\nROLLBACK;`,
    ),
    /balances/,
  );
  assert.equal(sql(checks), "");
  console.log("Verified trial balance, payments, stock cost and financial statements");
  console.log(
    "Verified browser approval, split receipts, concurrent reservations, four shipments, loss, relocation and ledger reconciliation",
  );
} finally {
  sql(
    `BEGIN; ALTER TABLE logistics_event DROP CONSTRAINT ${probe}; DROP SEQUENCE ${probe}; DELETE FROM journal WHERE sku=:'book'; DELETE FROM settlement WHERE document IN (SELECT number FROM logistics_doc WHERE sku=:'book'); DELETE FROM trade_price WHERE number IN (SELECT number FROM logistics_doc WHERE sku=:'book'); DELETE FROM delivery_date WHERE document IN (SELECT number FROM logistics_doc WHERE sku=:'book'); DELETE FROM logistics_event WHERE sku IN (:'sku',:'book'); DELETE FROM stock_count WHERE sku IN (:'sku',:'book'); DELETE FROM logistics_doc WHERE sku IN (:'sku',:'book'); DELETE FROM inventory_balance WHERE sku IN (:'sku',:'book'); DELETE FROM shelf WHERE warehouse='E01' AND bin='${spare}'; DELETE FROM purchase_event WHERE sku IN (:'sku',:'book'); DELETE FROM purchase_request WHERE sku IN (:'sku',:'book'); DELETE FROM product_audit WHERE sku IN (:'sku',:'book'); DELETE FROM product WHERE sku IN (:'sku',:'book'); COMMIT;`,
  );
}
