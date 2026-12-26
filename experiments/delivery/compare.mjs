import { join } from "node:path";
import { inspectArchive, run } from "./artifacts.mjs";
import { services, compareFindings } from "./evidence.mjs";
import { prepare } from "./prepare.mjs";

// The P7 images predate the revision label. Their running IDs must be checked separately.
export const previousRevision = "2ccc52baf4460aca51d646b5515fcf4023279815";
const migrationTree = (revision) =>
  run("git", ["rev-parse", "--verify", revision + ":backend/src/main/resources/db/migration"]);

export function compare({ dir, revision, images }) {
  const previous = {};
  for (const name of services) {
    previous[name] = inspectArchive(join(dir, "previous-" + name), "efl-p7-" + name + ":local");
  }
  const delta = compareFindings(previous, images);
  for (const name of services) {
    console.log(name, "added", delta[name].added.length, "removed", delta[name].removed.length);
  }
  const migrationsChanged = migrationTree(previousRevision) !== migrationTree(revision);
  console.log("Migration tree changed", migrationsChanged);
  return { previous, delta, migrationsChanged };
}

if (import.meta.main) await prepare(compare);
