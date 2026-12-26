import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { build, inspectArchive, run } from "./artifacts.mjs";
import { services, verifyCandidate } from "./evidence.mjs";

export async function prepare(use) {
  const revision = run("git", ["rev-parse", "--verify", "HEAD"]);
  const dir = mkdtempSync(join(tmpdir(), "efl-delivery-"));
  try {
    const images = {};
    for (const name of services) {
      const ref = build(revision, name);
      images[name] = inspectArchive(join(dir, name), ref);
    }
    const ids = verifyCandidate(images, revision);
    console.log("Checked revision", revision);
    return await use({ revision, images, ids, dir });
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
}

if (import.meta.main) await prepare(({ ids }) => console.log("Inspected only", ids));
