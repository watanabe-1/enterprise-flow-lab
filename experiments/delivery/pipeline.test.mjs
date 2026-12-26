import assert from "node:assert/strict";
import test from "node:test";
import { allow, trial } from "./pipeline.mjs";
const clean = () => ({
  migrationsChanged: false,
  delta: { backend: { added: [] }, frontend: { added: [] } },
});
test("検査不能・新規重大検出・DB移行変更は配備前に拒否する", () => {
  allow(clean());
  assert.throws(() => allow({ ...clean(), migrationsChanged: true }), /migration/);
  assert.throws(() => allow({ delta: clean().delta }));
  for (const service of ["backend", "frontend"]) {
    for (const severity of ["HIGH", "CRITICAL"]) {
      const result = clean();
      result.delta[service].added.push(severity + " demo");
      assert.throws(() => allow(result), /finding/);
    }
    const missing = clean();
    delete missing.delta[service];
    assert.throws(() => allow(missing));
  }
});

test("旧版の検査失敗なら変更せず、途中の失敗・業務検査失敗は復元を1回だけ行う", async () => {
  for (const failure of ["before", "apply", "verify", "restore", "none"]) {
    const calls = [];
    const step = (name) => async () => {
      calls.push(name);
      if (name === failure || (failure === "restore" && name === "verify")) throw Error(name);
    };
    const execution = trial({
      before: step("before"),
      apply: step("apply"),
      verify: step("verify"),
      restore: step("restore"),
    });
    if (failure === "none") {
      await execution;
      assert.deepEqual(calls, ["before", "apply", "verify"]);
      continue;
    }
    await assert.rejects(execution, failure === "restore" ? AggregateError : new RegExp(failure));
    assert.deepEqual(
      calls,
      failure === "before"
        ? ["before"]
        : failure === "apply"
          ? ["before", "apply", "restore"]
          : ["before", "apply", "verify", "restore"],
    );
  }
});
