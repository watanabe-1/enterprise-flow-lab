import assert from "node:assert/strict";

export const services = ["backend", "frontend"];
export const digest = /^sha256:[a-f0-9]{64}$/;

export function findings({ Metadata, Results }, imageID) {
  assert.match(imageID, digest);
  assert.equal(Metadata.ImageID, imageID, "検査対象のイメージが違います");
  assert.ok(Metadata.OS?.Family && Results.some((x) => x.Class === "os-pkgs"), "OS検査の証拠なし");
  return Results.filter((x) => x.Class === "os-pkgs")
    .flatMap((x) => {
      if (!("Vulnerabilities" in x)) return [];
      assert.ok(Array.isArray(x.Vulnerabilities));
      return x.Vulnerabilities.map((v) => {
        const fields = [v.Severity, v.VulnerabilityID, v.PkgName, v.InstalledVersion];
        assert.ok(
          ["HIGH", "CRITICAL"].includes(v.Severity) &&
            fields.every((f) => typeof f === "string" && f.length),
        );
        return fields.join(" ");
      });
    })
    .sort();
}

export function verifyPair(expected, actual) {
  for (const service of services) {
    assert.match(expected[service], digest);
    assert.equal(actual[service], expected[service], service + "のイメージIDが不一致");
  }
}

export function verifyCandidate(artifacts, revision) {
  assert.match(revision, /^[a-f0-9]{40}$/);
  const ids = {};
  for (const name of services) {
    const image = artifacts[name];
    assert.equal(image.ref, "efl-p8-" + name + ":" + revision, "候補のタグ不一致");
    assert.equal(image.revision, revision, "候補のGitリビジョン不一致");
    assert.match(image.manifest, digest);
    assert.match(image.id, digest);
    assert.ok(Array.isArray(image.issues), "検査結果の欠落");
    ids[name] = image.id;
  }
  assert.notEqual(ids.backend, ids.frontend);
  return ids;
}

export function compareFindings(previous, candidate) {
  const delta = {};
  for (const name of services) {
    const baseline = previous[name].issues;
    const next = candidate[name].issues;
    assert.ok(Array.isArray(baseline) && Array.isArray(next), "検査結果の欠落");
    const removed = [...baseline];
    const added = [];
    for (const finding of next) {
      const index = removed.indexOf(finding);
      if (index < 0) added.push(finding);
      else removed.splice(index, 1);
    }
    delta[name] = { added, removed };
  }
  return delta;
}
