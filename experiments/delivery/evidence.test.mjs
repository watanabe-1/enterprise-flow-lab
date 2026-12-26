import assert from "node:assert/strict";
import test from "node:test";
import { findings, verifyPair, verifyCandidate, compareFindings } from "./evidence.mjs";

const digest = (c) => "sha256:" + c.repeat(64);
const sample = {
  Metadata: { OS: { Family: "debian", Name: "12" }, ImageID: digest("a") },
  Results: [
    {
      Class: "os-pkgs",
      Vulnerabilities: [
        { Severity: "HIGH", VulnerabilityID: "example-1", PkgName: "demo", InstalledVersion: "1" },
      ],
    },
  ],
};
test("検査結果の実体が違う、OSの結果がない、結果が壊れた場合は拒否", () => {
  assert.throws(() => findings(sample, digest("b")));
  for (const Results of [
    [],
    [{ Class: "os-pkgs", Vulnerabilities: [{}] }],
    [{ Class: "lang-pkgs" }],
  ]) {
    assert.throws(() => findings({ ...sample, Results }, digest("a")));
  }
  assert.equal(findings(sample, digest("a")).length, 1);
  assert.deepEqual(findings({ ...sample, Results: [{ Class: "os-pkgs" }] }, digest("a")), []);
});
test("APIと画面の両方について検査したイメージIDと稼働IDを照合する", () => {
  const pair = { backend: digest("a"), frontend: digest("b") };
  verifyPair(pair, { ...pair });
  assert.throws(() => verifyPair(pair, { ...pair, frontend: digest("c") }));
  assert.throws(() => verifyPair(pair, { ...pair, backend: digest("b") }));
  assert.throws(() => verifyPair({}, {}));
  assert.throws(() =>
    verifyPair(
      { backend: "latest", frontend: "latest" },
      { backend: "latest", frontend: "latest" },
    ),
  );
});

test("同一コミットでない組合せや候補タグの取り違えを拒否", () => {
  const rev = "a".repeat(40);
  const image = (name, c) => ({
    ref: "efl-p8-" + name + ":" + rev,
    revision: rev,
    manifest: digest(c),
    id: digest(c),
    issues: [],
  });
  const pair = { backend: image("backend", "b"), frontend: image("frontend", "c") };
  assert.deepEqual(verifyCandidate(pair, rev), { backend: digest("b"), frontend: digest("c") });
  for (const change of [
    { revision: "b".repeat(40) },
    { ref: pair.frontend.ref },
    { issues: undefined },
    { id: pair.frontend.id },
  ]) {
    assert.throws(() => verifyCandidate({ ...pair, backend: { ...pair.backend, ...change } }, rev));
  }
});

test("同数でも脆弱性の入替・重大度変更・サービス間の移動を区別する", () => {
  const a = "HIGH example-1 demo 1";
  const b = "HIGH example-2 demo 1";
  const c = "CRITICAL example-2 demo 1";
  const pair = (backend, frontend) => ({
    backend: { issues: backend },
    frontend: { issues: frontend },
  });
  const original = pair([a, b], []);
  const delta = compareFindings(original, pair([c], [a]));
  assert.deepEqual(delta.backend, { added: [c], removed: [a, b] });
  assert.deepEqual(delta.frontend, { added: [a], removed: [] });
  assert.deepEqual(compareFindings(original, pair([b, a], [])).backend, { added: [], removed: [] });
  assert.deepEqual(compareFindings(original, pair([a, a], [])).backend, {
    added: [a],
    removed: [b],
  });
  assert.throws(() => compareFindings(original, pair([], null)));
});
