import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

const types = "feat|fix|docs|test|refactor|perf|build|ci|chore|style|revert";
const title = new RegExp(`^(?:${types})(?:\\([a-z0-9]+(?:-[a-z0-9]+)*\\))?!?: \\S.*$`, "u");
const branch = new RegExp(`^(?:${types})/[a-z0-9]+(?:-[a-z0-9]+)*$`);

export function checkTitle(value) {
  assert.ok(
    title.test(value) && value.trim() === value && [...value].length <= 100,
    "Use a Conventional Commit title (up to 100 characters), e.g. feat(catalog): 商品を登録する",
  );
}

export function checkPullRequest(head, subject, author) {
  if (author === "dependabot[bot]" && head.startsWith("dependabot/")) return;
  assert.ok(branch.test(head), "Use type/short-description, e.g. feat/12-product-create");
  checkTitle(subject);
}

const [mode, file] = process.argv.slice(2);
if (mode === "commit") {
  checkTitle(readFileSync(file, "utf8").split(/\r?\n/)[0]);
} else if (mode === "pr") {
  const { pull_request: pr } = JSON.parse(readFileSync(process.env.GITHUB_EVENT_PATH, "utf8"));
  checkPullRequest(pr.head.ref, pr.title, pr.user.login);
}
