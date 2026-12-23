import assert from "node:assert/strict";
import test from "node:test";
import { checkTitle, checkPullRequest } from "./git-policy.mjs";

test("accepts Japanese subjects, optional scopes and breaking changes", () => {
  checkTitle("docs: 入荷手順を追加");
  checkPullRequest("feat/12-product-create", "feat(catalog)!: 商品を登録する", "developer");
  checkTitle("fix: " + "a".repeat(95));
});

test("rejects invalid titles and branch names", () => {
  for (const bad of ["update", "fix: ", "fix:  x", "fix: " + "a".repeat(96)]) {
    assert.throws(() => checkTitle(bad));
  }
  for (const head of ["main", "feat/Bad_name", "feature/a", "docs/-"]) {
    assert.throws(() => checkPullRequest(head, "fix: adjust test", "developer"));
  }
});

test("only Dependabot gets its generated naming convention", () => {
  checkPullRequest("dependabot/maven/example", "Bump example", "dependabot[bot]");
  assert.throws(() => checkPullRequest("dependabot/maven/example", "Bump example", "developer"));
});
