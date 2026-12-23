import { randomBytes } from "node:crypto";
import { existsSync, writeFileSync } from "node:fs";

for (const prefix of ["LOGIN", "VERIFY"]) {
  const path = ".env." + prefix.toLowerCase();
  if (existsSync(path)) continue;
  const roles = ["PURCHASING", "WAREHOUSE", "SALES", "ACCOUNTING", "ADMIN"];
  const values = roles.map((role) => prefix + "_" + role + "=" + randomBytes(24).toString("hex"));
  writeFileSync(path, values.join("\n") + "\n", { flag: "wx", mode: 0o600 });
}
