import assert from "node:assert/strict";
import { YAML } from "bun";

const spec = YAML.parse(await Bun.file("docs/specifications/products.yaml").text());
assert.equal(spec.openapi, "3.1.1");
function checkRefs(value, root = value) {
  if (!value || typeof value !== "object") return;
  if (value.$ref) {
    const keys = value.$ref.split("/");
    assert.equal(keys.shift(), "#");
    assert.ok(
      keys.reduce((node, key) => node?.[key], root),
      value.$ref,
    );
  }
  Object.values(value).forEach((item) => checkRefs(item, root));
}
checkRefs(spec);
const closing = YAML.parse(await Bun.file("docs/specifications/closing.yaml").text());
checkRefs(closing);
assert.deepEqual(jsonClosingActions(), ["RUN", "CLOSE"]);
function jsonClosingActions() {
  return closing.paths["/api/closing"].post.requestBody.content["application/json"].schema
    .properties.action.enum;
}
assert.ok(closing.paths["/api/closing/{month}/csv"].get.responses[200].content["text/csv"]);
const purchase = YAML.parse(await Bun.file("docs/specifications/purchase-requests.yaml").text());
assert.equal(purchase.openapi, "3.1.1");
checkRefs(purchase);
const requests = purchase.paths["/api/purchase-requests"].post.responses;
assert.deepEqual(requests[200].content, requests[201].content);
assert.equal(purchase.components.schemas.Submission.properties.quantity.minimum, 1);
assert.ok(!Object.hasOwn(purchase.components.schemas.Document.properties, "requestKey"));

const { get, post } = spec.paths["/api/products"];
const json = (message) => message.content["application/json"];
const sku = spec.components.schemas.Create.properties.sku;
const valid = (s) =>
  s.length >= sku.minLength && s.length <= sku.maxLength && new RegExp(sku.pattern).test(s);
for (const value of ["A", "0", "A-1-B", "AC-002", "A".repeat(32)]) assert.ok(valid(value));
for (const value of ["", " ", "-A", "A-", "A--B", "---", "a", "Ａ", "A".repeat(33)])
  assert.ok(!valid(value));
const input = json(post.requestBody).examples.valid.value;
const created = json(post.responses[201]).example;
assert.deepEqual(created, { ...input, version: 0, retired: false });
assert.deepEqual(json(get.responses[200]).example, [created]);
assert.deepEqual(json(post.responses[409]).example, { field: "sku", code: "duplicate" });
assert.equal(post.responses[400].$ref, "#/components/responses/Invalid");
assert.deepEqual(json(spec.components.responses.Invalid).example, {
  field: "sku",
  code: "invalid",
});
console.log("Verified catalog contract references, SKU boundaries and response examples");
const logistics = YAML.parse(await Bun.file("docs/specifications/logistics.yaml").text());
checkRefs(logistics);
assert.equal(logistics.openapi, "3.1.1");
const actions = logistics.components.schemas.Command.properties.action.enum;
for (const name of [
  "ORDER",
  "RECEIVE",
  "ACCEPT",
  "REJECT",
  "STORE",
  "SALE",
  "RESERVE",
  "CANCEL",
  "PICK",
  "PACK",
  "SHIP",
  "RETURN",
  "RELEASE",
  "DEFECT",
  "ADJUST",
  "AUTHORIZE",
])
  assert.ok(actions.includes(name));
assert.ok(!Object.hasOwn(logistics.components.schemas.Event.properties, "request_key"));
console.log("Verified logistics references, operations and private fields");
const counts = logistics.paths["/api/logistics/counts"].post;
assert.equal(json(counts.requestBody).schema.$ref, "#/components/schemas/CountCommand");
assert.equal(logistics.components.schemas.CountCommand.properties.bins.minItems, 2);
assert.ok(logistics.components.schemas.Board.required.includes("counts"));
assert.ok(logistics.components.schemas.Stock.required.includes("sellable"));
const accounting = YAML.parse(await Bun.file("docs/specifications/accounting.yaml").text());
checkRefs(accounting);
for (const name of ["Item", "Settlement"]) {
  const schema = accounting.components.schemas[name];
  assert.ok(schema.required.includes("imported"));
  assert.equal(schema.properties.imported.type, "boolean");
}
assert.ok(logistics.components.schemas.Board.required.includes("schedules"));
assert.equal(
  json(logistics.paths["/api/delivery-dates"].post.requestBody).schema.properties.revision.minimum,
  0,
);
assert.ok(
  json(accounting.paths["/api/accounting/bills"].get.responses[200]).schema.required.includes(
    "lines",
  ),
);
assert.ok(
  json(accounting.paths["/api/accounting/annual"].get.responses[200]).schema.required.includes(
    "carry",
  ),
);
const [payment, reverse] = json(accounting.paths["/api/accounting"].post.requestBody).schema.oneOf;
assert.deepEqual(payment.properties.action.enum, ["COLLECT", "PAY", "REPAY"]);
assert.equal(reverse.properties.action.const, "REVERSE");
assert.equal(logistics.components.schemas.Command.properties.unitPrice.maximum, 100000000);
console.log("Verified accounting operations and references");
const planning = YAML.parse(await Bun.file("docs/specifications/replenishment.yaml").text());
checkRefs(planning);
const readPlan = planning.paths["/api/planning"];
assert.deepEqual(Object.keys(readPlan), ["get"]);
assert.deepEqual(
  readPlan.get.parameters.slice(1).map((p) => p.schema.default),
  [7, 3, 7],
);
assert.equal(planning.components.schemas.Plan.properties.days.minItems, 28);
assert.ok(!planning.components.schemas.Row.required.includes("gross"));
console.log("Verified replenishment contract and defaults");
