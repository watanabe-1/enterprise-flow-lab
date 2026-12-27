import { execFileSync, spawn } from "node:child_process";
import { once } from "node:events";
import { existsSync } from "node:fs";

import { project, publishedPort } from "./quality-project.mjs";

process.env.COMPOSE_PROJECT_NAME = project;
const isolated = project !== "efl-quality";
process.env.API_PORT = isolated ? "0" : "28080";
process.env.WEB_PORT = isolated ? "0" : "23000";
process.env.CATALOG_WRITE_TESTS = "true";
process.env.AUTH_PORT = isolated ? "0" : "28180";
process.env.AUTH_ORIGIN = "http://keycloak:8080";
process.env.WEB_ORIGIN = "http://frontend:3000";

function run(executable, args, cwd = ".") {
  console.log("+", executable, ...args);
  execFileSync(executable, args, { cwd, stdio: "inherit" });
}
const compose = (...args) => run("docker", ["compose", ...args]);
const script = (name, ...args) => run("node", ["scripts/" + name + ".mjs", ...args]);

function screenUnit(area) {
  const tests = [];
  if (!area || area === "catalog") tests.push("tests/catalog.test.jsx");
  if (!area || area === "calendar") tests.push("tests/schedule.test.jsx");
  run("bun", ["test", "--coverage", ...tests], "frontend");
}

function fast() {
  run("bun", ["install", "--frozen-lockfile"], "frontend");
  script("format");
  script("docs");
  run("bun", ["scripts/contract.mjs"]);
  if (process.env.GITHUB_ACTIONS === "true")
    run("bun", ["test", "experiments/redeploy/manifest.test.mjs"]);
  run("node", [
    "--test",
    "scripts/git-policy.test.mjs",
    "scripts/operations.test.mjs",
    "scripts/quality-project.test.mjs",
    "scripts/verify.test.mjs",
    "experiments/redeploy/check.test.mjs",
    "experiments/recovery/check.test.mjs",
    "experiments/delivery/evidence.test.mjs",
    "experiments/delivery/pipeline.test.mjs",
  ]);
  run("actionlint", []);
  run("ghalint", ["run"]);
  run("pinact", ["run", "--fix=false", "--no-api"]);
  run("zizmor", ["--offline", ".github/workflows"]);
  screenUnit();
  run("bun", ["run", "typecheck"], "frontend");
  script("security", "secrets");
}

async function integration() {
  compose("config", "--quiet");
  script("check-images");
  const prepare = async (...args) => {
    const child = spawn("docker", ["compose", ...args], { stdio: "inherit" });
    const [status] = await once(child, "close");
    if (status !== 0) throw Error("Compose failed: " + args.join(" "));
  };
  const results = await Promise.allSettled([
    prepare("-f", "compose.yaml", "-f", ".devcontainer/compose.yaml", "build", "workspace"),
    prepare("--profile", "test", "pull", "--policy", "missing", "e2e"),
  ]);
  for (const result of results) if (result.status === "rejected") throw result.reason;
  compose("up", "-d", "--build", "--force-recreate", "--wait", "--wait-timeout", "1200");
  if (isolated) {
    process.env.API_PORT = publishedPort("backend", 8080);
    process.env.WEB_PORT = publishedPort("frontend", 3000);
    process.env.AUTH_PORT = publishedPort("keycloak", 8080);
  }
  compose("exec", "-T", "backend", "cat", "target/site/jacoco/jacoco.csv");
  compose("exec", "-T", "frontend", "bun", "audit", "--audit-level=high");
  script("catalog-proof");
  script("browser");
  script("closing");
  script("operations");
  script("enterprise-cycle");
  script("shipments");
}

function prepareCompose() {
  if (!existsSync(".env")) script("init");
  script("auth-init");
}

const [command = "all", area, ...extra] = process.argv.slice(2);
if (command === "unit") {
  if (extra.length || (area !== undefined && !["catalog", "planning", "calendar"].includes(area))) {
    throw Error("Expected unit [catalog|planning|calendar]");
  }
  if (area !== "planning") {
    run("bun", ["install", "--frozen-lockfile"], "frontend");
    screenUnit(area);
  }
  if (area !== "catalog") {
    prepareCompose();
    const tests = [];
    if (!area || area === "planning") tests.push("MovingAverageTest", "PlanningBoundaryTest");
    if (!area || area === "calendar") tests.push("BusinessCalendarTest");
    const maven = ["mvn", "-B", "-ntp", "-Dtest=" + tests.join(","), "test"];
    compose("run", "--rm", "--no-deps", "-T", "backend", ...maven);
  }
} else if (!["all", "fast", "integration", "images", "down", "logs"].includes(command)) {
  throw Error("Expected all, fast, unit, integration, images, logs or down");
}
if (command === "all" || command === "fast") fast();
if (command !== "fast" && command !== "unit") prepareCompose();
if (command === "all" || command === "integration") await integration();
if (command === "all" || command === "images") {
  const failed = [];
  for (const args of [["security", "images"], ["java-audit"]]) {
    try {
      script(...args);
    } catch (error) {
      failed.push(error);
    }
  }
  if (failed.length) throw new AggregateError(failed, "Security checks failed");
}
if (command === "logs") compose("logs", "--tail", "100");
if (command === "down") compose("--profile", "stream", "down");
