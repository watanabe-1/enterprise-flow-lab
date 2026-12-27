import test from "node:test";
import assert from "node:assert/strict";
import { mkdirSync, mkdtempSync, writeFileSync, unlinkSync, rmdirSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { localPort, projectFor } from "./quality-project.mjs";

test("independent worktrees keep stable, separate Compose names", (t) => {
  const roots = ["main", "a", "b"].map((kind) => {
    const root = mkdtempSync(join(tmpdir(), "efl-test-"));
    const git = join(root, ".git");
    if (kind === "main") mkdirSync(git);
    else writeFileSync(git, "gitdir: fixture");
    t.after(() => {
      if (kind === "main") rmdirSync(git);
      else unlinkSync(git);
      rmdirSync(root);
    });
    return root;
  });
  const names = roots.map(projectFor);
  assert.equal(names[0], "efl-quality");
  assert.equal(new Set(names).size, 3);
  assert.deepEqual(roots.map(projectFor), names);
});

test("reject external, ambiguous and invalid bindings", () => {
  assert.equal(localPort("127.0.0.1:45678\r\n"), "45678");
  for (const value of [
    "0.0.0.0:45678",
    "127.0.0.1:0",
    "127.0.0.1:65536",
    "127.0.0.1:1\n127.0.0.1:2",
  ]) {
    assert.throws(() => localPort(value));
  }
});
