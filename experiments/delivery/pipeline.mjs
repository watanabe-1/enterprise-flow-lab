import assert from "node:assert/strict";
import { services } from "./evidence.mjs";

export function allow({ migrationsChanged, delta }) {
  assert.equal(migrationsChanged, false, "migration change or missing evidence");
  for (const name of services) {
    const added = delta?.[name]?.added;
    assert.ok(Array.isArray(added), "missing scan");
    assert.equal(added.length, 0, name + " has a new finding");
  }
}

export async function trial({ before, apply, verify, restore }) {
  await before();
  try {
    await apply();
    await verify();
  } catch (error) {
    try {
      await restore();
    } catch (recovery) {
      throw new AggregateError(
        [error, recovery],
        "旧版の復元を確認できません。業務再開を保留してください",
      );
    }
    throw error;
  }
}
