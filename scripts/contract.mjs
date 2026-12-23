import assert from "node:assert/strict";
import { YAML } from "bun";

const spec = YAML.parse(await Bun.file("docs/specifications/products.yaml").text());
assert.equal(spec.openapi, "3.1.1");
function checkRefs(value) {
  if (!value || typeof value !== "object") return;
  if (value.$ref) {
    const keys = value.$ref.split("/");
    assert.equal(keys.shift(), "#");
    assert.ok(
      keys.reduce((node, key) => node?.[key], spec),
      value.$ref,
    );
  }
  Object.values(value).forEach(checkRefs);
}
checkRefs(spec);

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
