import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { existsSync, readFileSync } from "node:fs";

const images = execFileSync("docker", ["compose", "--profile", "test", "config", "--images"], {
  encoding: "utf8",
})
  .trim()
  .split(/\r?\n/);
const dockerfile = readFileSync(".devcontainer/Dockerfile", "utf8");
const bases = Array.from(dockerfile.matchAll(/^FROM\s+(\S+)/gim), (match) => match[1]);

const maven = images.filter((image) => image.startsWith("maven:"));
assert.equal(maven.length, 1, "Expected one Maven image in Compose");
assert.ok(bases.includes(maven[0]), "Align Maven in Dockerfile and compose.yaml");
const java = readFileSync("backend/pom.xml", "utf8").match(
  /<java.version>(\d+)<\/java.version>/,
)?.[1];
assert.ok(java && maven[0].endsWith(`-temurin-${java}`), "Check the POM and Maven JDK");

const bun = execFileSync("bun", ["--version"], { encoding: "utf8" }).trim();
assert.ok(bases.includes(`oven/bun:${bun}`), "Align Bun in aqua and Dockerfile");
assert.ok(
  bases.some((base) => base.startsWith(`node:${process.versions.node}-`)),
  "Align Node.js in aqua and Dockerfile",
);
assert.ok(existsSync("frontend/bun.lock"), "Commit frontend/bun.lock");
assert.ok(!existsSync("frontend/package-lock.json"), "Use Bun only in frontend");
const playwright = JSON.parse(readFileSync("frontend/package.json", "utf8")).devDependencies[
  "@playwright/test"
];
assert.ok(
  images.includes(`mcr.microsoft.com/playwright:v${playwright}-noble`),
  "Align the Playwright package and browser image",
);
console.log(`Matched Node.js ${process.versions.node}, Bun ${bun}, ${maven[0]}`);
