import { randomBytes } from "node:crypto";
import { writeFileSync } from "node:fs";
import "./auth-init.mjs";

writeFileSync(".env", "DB_PASSWORD=" + randomBytes(32).toString("hex") + "\n", {
  flag: "wx",
  mode: 0o600,
});
