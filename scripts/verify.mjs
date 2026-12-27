import { execFileSync, spawn } from "node:child_process";
import { once } from "node:events";
import { existsSync } from "node:fs";

// Keep the verification database independent of the default development project.
process.env.COMPOSE_PROJECT_NAME = "efl-quality";
process.env.API_PORT = "28080";
process.env.WEB_PORT = "23000";
process.env.CATALOG_WRITE_TESTS = "true";
process.env.AUTH_PORT = "28180";
process.env.AUTH_ORIGIN = "http://keycloak:8080";
process.env.WEB_ORIGIN = "http://frontend:3000";

function run(executable, args, cwd = ".") {
  console.log("+", executable, ...args);
  execFileSync(executable, args, { cwd, stdio: "inherit" });
}
const compose = (...args) => run("docker", ["compose", ...args]);
const script = (name, ...args) => run("node", ["scripts/" + name + ".mjs", ...args]);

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
    "experiments/redeploy/check.test.mjs",
    "experiments/recovery/check.test.mjs",
    "experiments/delivery/evidence.test.mjs",
    "experiments/delivery/pipeline.test.mjs",
  ]);
  run("actionlint", []);
  run("ghalint", ["run"]);
  run("pinact", ["run", "--fix=false", "--no-api"]);
  run("zizmor", ["--offline", ".github/workflows"]);
  run("bun", ["test", "--coverage", "tests/catalog.test.jsx"], "frontend");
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
  compose("exec", "-T", "backend", "cat", "target/site/jacoco/jacoco.csv");
  compose("exec", "-T", "frontend", "bun", "audit", "--audit-level=high");
  script("catalog-proof");
  script("browser");
  script("closing");
  script("operations");
  script("shipments");
}

const command = process.argv[2] ?? "all";
if (!["all", "fast", "integration", "images", "down", "logs"].includes(command)) {
  throw Error("Expected all, fast, integration, images, logs or down");
}
if (command === "all" || command === "fast") fast();
if (command !== "fast" && !existsSync(".env")) script("init");
if (command !== "fast") script("auth-init");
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
