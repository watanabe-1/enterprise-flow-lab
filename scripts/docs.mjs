import { execFileSync } from "node:child_process";
import { readFileSync } from "node:fs";
import { posix } from "node:path";

const files = new Set(
  execFileSync("git", ["ls-files", "-z", "--cached", "--others", "--exclude-standard"], {
    encoding: "utf8",
  })
    .split("\0")
    .filter(Boolean),
);
const headings = new Map();
const errors = [];
let count = 0;
for (const file of files) {
  if (!file.endsWith(".md")) continue;
  const body = readFileSync(file, "utf8").replace(
    /^\x60\x60\x60[^\n]*\n[\s\S]*?^\x60\x60\x60/gm,
    "",
  );
  const ids = new Set();
  for (const [, heading] of body.matchAll(/^#{1,6} +(.+)$/gm)) {
    const id = heading
      .trim()
      .toLowerCase()
      .replace(/[^\p{L}\p{N}\p{M}_ -]/gu, "")
      .replaceAll(" ", "-");
    let unique = id;
    for (let i = 1; ids.has(unique); i++) unique = id + "-" + i;
    ids.add(unique);
  }
  headings.set(file, { ids, body });
}
for (const [file, { body }] of headings) {
  for (const [, href] of body.matchAll(/\]\(([^)\s]+)\)/g)) {
    if (/^(https?:|mailto:)/i.test(href)) continue;
    const [path, anchor] = decodeURIComponent(href).split("#");
    const target = path ? posix.join(posix.dirname(file), path) : file;
    count++;
    if (!files.has(target) || (anchor && !headings.get(target)?.ids.has(anchor))) {
      errors.push(`${file} -> ${href}`);
    }
  }
}
if (errors.length) throw Error(errors.join("\n"));
console.log(`Verified ${count} relative links in ${headings.size} Markdown files`);
