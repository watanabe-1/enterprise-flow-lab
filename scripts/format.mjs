import { execFileSync } from "node:child_process";

const files = [
  "scripts/*.mjs",
  "experiments/redeploy/*.mjs",
  "experiments/recovery/*.mjs",
  "experiments/delivery/*.mjs",
  "experiments/performance/*.{mjs,java,js}",
  "backend/src/**/*.java",
  "experiments/shipments/src/**/*.java",
  "frontend/{app,tests}/**/*.{ts,tsx,jsx,css}",
  "frontend/*.json",
  ".github/**/*.yml",
  ".devcontainer/*.json",
  ".prettierrc.json",
];

execFileSync(
  process.execPath,
  [
    "frontend/node_modules/prettier/bin/prettier.cjs",
    process.argv.includes("--write") ? "--write" : "--check",
    ...files,
  ],
  { stdio: "inherit" },
);
