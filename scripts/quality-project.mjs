import { execFileSync } from "node:child_process";
import { createHash } from "node:crypto";
import { realpathSync, statSync } from "node:fs";
import { join } from "node:path";

export function projectFor(root) {
  const path = realpathSync.native(root);
  const git = statSync(join(path, ".git"));
  if (git.isDirectory()) return "efl-quality";
  if (!git.isFile()) throw Error("Expected a Git worktree");
  const suffix = createHash("sha256")
    .update(path + ":" + git.birthtimeMs)
    .digest("hex")
    .slice(0, 16);
  return "efl-quality-" + suffix;
}

export const project = projectFor(process.cwd());
export const scanCache = project === "efl-quality" ? "efl-trivy-cache" : project + "-trivy-cache";

export function localPort(binding) {
  const port = /^127[.]0[.]0[.]1:(\d+)$/.exec(binding.trim())?.[1];
  if (!port || Number(port) < 1 || Number(port) > 65535) throw Error("Expected a loopback port");
  return port;
}

export function publishedPort(service, port) {
  return localPort(
    execFileSync("docker", ["compose", "port", service, String(port)], { encoding: "utf8" }),
  );
}
