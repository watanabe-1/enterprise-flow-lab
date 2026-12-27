import { project } from "./quality-project.mjs";
import { readFileSync } from "node:fs";
import { execFileSync } from "node:child_process";
import assert from "node:assert/strict";

if (process.env.COMPOSE_PROJECT_NAME !== project)
  throw Error("Only the isolated quality project is supported");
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
      "-At",
    ],
    { input, encoding: "utf8" },
  ).trim();
}
function checkPlanning() {
  assert.equal(sql("SELECT count(*) FROM product WHERE sku='PLAN-LAB';"), "0");
  sql("BEGIN;\n" + readFileSync("backend/src/test/resources/planning.sql", "utf8") + "\nCOMMIT;");
  try {
    const snapshot = () =>
      sql(
        [
          "product",
          "inventory_balance",
          "logistics_doc",
          "logistics_event",
          "shipment_outbox",
          "journal",
          "settlement",
          "accounting_period",
          "close_day",
          "close_line",
          "close_run",
          "purchase_request",
        ]
          .map((t) => "SELECT '" + t + "',to_jsonb(r)::text FROM " + t + " r ORDER BY 2;")
          .join("\n"),
      );
    const before = snapshot();
    execFileSync(
      "docker",
      [
        "compose",
        "run",
        "--rm",
        "--no-deps",
        "e2e",
        "node",
        "node_modules/@playwright/test/cli.js",
        "test",
        "tests/planning.spec.ts",
        "--workers=1",
        "--reporter=line",
        "--output=/tmp/results",
      ],
      { stdio: "inherit" },
    );
    assert.equal(snapshot(), before);
    console.log("Verified replenishment and unchanged business records");
  } finally {
    sql(`BEGIN;
 DELETE FROM logistics_event WHERE sku='PLAN-LAB';
 DELETE FROM inventory_balance WHERE sku='PLAN-LAB';
 DELETE FROM logistics_doc WHERE sku='PLAN-LAB';
 DELETE FROM product WHERE sku='PLAN-LAB';
 COMMIT;`);
  }
}
function exercise(interrupt) {
  assert.equal(
    sql(
      "SELECT closed_through,(SELECT count(*) FROM close_run),(SELECT count(*) FROM journal),(SELECT count(*) FROM product WHERE sku='CLOSE-LAB') FROM accounting_period;",
    ),
    "1970-01-01|0|0|0",
  );
  const fixture = readFileSync("backend/src/test/resources/closing.sql", "utf8");
  const fault = interrupt
    ? "CREATE SEQUENCE close_probe; ALTER TABLE close_line ADD CONSTRAINT close_probe CHECK(CASE WHEN day='2024-02-12' THEN nextval('close_probe')>1 ELSE true END);"
    : "";
  sql("BEGIN;\n" + fixture + "\n" + fault + " COMMIT;");
  try {
    execFileSync(
      "docker",
      [
        "compose",
        "run",
        "--rm",
        "--no-deps",
        "-e",
        "INTERRUPT=" + interrupt,
        "e2e",
        "node",
        "node_modules/@playwright/test/cli.js",
        "test",
        "tests/closing.spec.ts",
        "--workers=1",
        "--reporter=line",
        "--output=/tmp/results",
      ],
      { stdio: "inherit" },
    );
    assert.equal(
      sql("SELECT string_agg(outcome,',' ORDER BY id) FROM close_attempt;"),
      interrupt ? "FAILED,REVIEW" : "REVIEW",
    );
    if (interrupt) checkPlanning();
    assert.equal(sql("SELECT closed_through FROM accounting_period;"), "2024-02-29");
    assert.equal(sql(readFileSync("scripts/closing-check.sql", "utf8")), "");
    assert.equal(sql("SELECT count(*) FROM close_problems;"), "0");
    return sql(
      "SELECT day,entries,turnover FROM close_day ORDER BY day;SELECT day,account,debit,credit FROM close_line ORDER BY day,account;SELECT * FROM close_trial ORDER BY code;SELECT * FROM close_items ORDER BY document;SELECT * FROM close_inventory ORDER BY sku;",
    );
  } finally {
    sql(`BEGIN;
 ${interrupt ? "ALTER TABLE close_line DROP CONSTRAINT close_probe; DROP SEQUENCE close_probe;" : ""}
 UPDATE accounting_period SET closed_through='1970-01-01' WHERE closed_through='2024-02-29';
 DELETE FROM close_attempt WHERE period_end='2024-02-29';
 DELETE FROM close_line WHERE period_end='2024-02-29';
 DELETE FROM close_day WHERE period_end='2024-02-29';
 DELETE FROM close_input WHERE period_end='2024-02-29';
 DELETE FROM close_run WHERE period_end='2024-02-29';
 DELETE FROM journal WHERE sku='CLOSE-LAB';
 DELETE FROM settlement WHERE document IN ('GI-LAB','GR-LAB1','GR-LAB2');
 DELETE FROM trade_price WHERE number IN ('PO-LAB','SO-LAB');
 DELETE FROM logistics_event WHERE sku='CLOSE-LAB';
 DELETE FROM inventory_balance WHERE sku='CLOSE-LAB';
 DELETE FROM logistics_doc WHERE sku='CLOSE-LAB';
 DELETE FROM product WHERE sku='CLOSE-LAB';
 COMMIT;`);
  }
}
assert.equal(exercise(false), exercise(true));
console.log("Verified monthly results after retry");
