import { execFileSync } from "node:child_process";
import { randomBytes } from "node:crypto";
import { project } from "./quality-project.mjs";
import { verifyRecovery } from "../experiments/recovery/cycle.mjs";

if (process.env.COMPOSE_PROJECT_NAME !== project) throw Error("Use the isolated quality project");
const name = "cycle_run_" + randomBytes(8).toString("hex");
function compose(...args) {
  execFileSync("docker", ["compose", ...args], { stdio: "inherit" });
}
compose("exec", "-T", "db", "createdb", "-U", "flow", name);
compose(
  "run",
  "--rm",
  "--no-deps",
  "-e",
  "SPRING_DATASOURCE_URL=jdbc:postgresql://db:5432/" + name,
  "-e",
  "ENTERPRISE_CYCLE=true",
  "backend",
  "mvn",
  "-B",
  "-ntp",
  "-Dtest=EnterpriseCycleTest",
  "test",
);
await verifyRecovery(name);
