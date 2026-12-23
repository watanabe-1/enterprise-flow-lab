import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { readFileSync, writeFileSync } from "node:fs";

const dockerfile = readFileSync(".devcontainer/Dockerfile", "utf8");
const path = "aqua/aqua.yaml";
const original = readFileSync(path, "utf8");
let config = original;

for (const [pattern, prefix] of [
  [/^FROM node:(\d+\.\d+\.\d+)-/m, "nodejs/node@v"],
  [/^FROM oven\/bun:(\d+\.\d+\.\d+) AS/m, "oven-sh/bun@bun-v"],
]) {
  const version = dockerfile.match(pattern)?.[1];
  assert.ok(version, `Check Dockerfile tag for ${prefix}`);
  const entries = config
    .split(/\r?\n/)
    .filter((line) => line.trim().startsWith("- name: " + prefix));
  assert.equal(entries.length, 1, `Expected one aqua entry for ${prefix}`);
  assert.match(entries[0].split(prefix)[1], /^\d+\.\d+\.\d+$/);
  config = config.replace(entries[0], `  - name: ${prefix}${version}`);
}

if (config !== original) writeFileSync(path, config);
execFileSync("aqua", ["update-checksum", "--prune"], { stdio: "inherit" });
console.log("Review aqua/aqua.yaml and aqua/aqua-checksums.json before installing.");
