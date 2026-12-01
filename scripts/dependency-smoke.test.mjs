// Guards the committed dependency-smoke manifest (docs/acceptance/dependency-smoke.json).
//
// The authoritative grammar is the shared browser capability's `validateManifest`. That module is
// installed per machine under ~/.agents/browser and is not present on a CI runner, so this test
// always runs a structural subset of the same rules (version, ordered unique slug ids, surfaces,
// Browser anchor + expect, start_url, runbook path) and, when the capability is installed, also
// runs the real `validateManifest` over the manifest.

import assert from "node:assert/strict";
import { existsSync, readFileSync } from "node:fs";
import { homedir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";
import { pathToFileURL } from "node:url";

const MANIFEST_URL = new URL("../docs/acceptance/dependency-smoke.json", import.meta.url);
const manifest = JSON.parse(readFileSync(MANIFEST_URL, "utf8"));

const SURFACES = ["HTTP", "Browser", "Terminal"];

function assertManifestShape(doc) {
  assert.equal(doc.manifest_version, 2, "manifest_version must be 2");

  assert.ok(Array.isArray(doc.intents) && doc.intents.length > 0, "intents must be non-empty");
  const hasBrowser = doc.intents.some((intent) => intent.surface === "Browser");
  if (hasBrowser) {
    assert.match(doc.start_url ?? "", /^https?:\/\//, "start_url is required for Browser intents");
  }

  const seen = new Set();
  for (const intent of doc.intents) {
    assert.match(intent.id, /^[a-z0-9][a-z0-9._-]*$/, `bad intent id ${intent.id}`);
    assert.ok(!seen.has(intent.id), `duplicate intent id ${intent.id}`);
    seen.add(intent.id);

    assert.ok(SURFACES.includes(intent.surface), `unknown surface ${intent.surface}`);
    assert.equal(typeof intent.intent, "string");

    if (intent.surface === "Browser") {
      assert.ok(intent.anchor, `${intent.id} needs an anchor`);
      assert.ok(intent.expect, `${intent.id} needs expect`);
    }
  }

  const runbookUrl = new URL(`../${doc.runbook}`, import.meta.url);
  assert.ok(existsSync(runbookUrl), `runbook ${doc.runbook} does not exist`);
}

test("the dependency-smoke manifest is structurally valid", () => {
  assertManifestShape(manifest);
});

test("the dependency-smoke manifest validates against the shared schema when installed", async (t) => {
  const schemaPath = join(homedir(), ".agents", "browser", "schema.mjs");
  if (!existsSync(schemaPath)) {
    t.diagnostic(`shared browser schema not installed at ${schemaPath}; structural checks stand`);
    return;
  }
  const schema = await import(pathToFileURL(schemaPath).href);
  schema.validateManifest(manifest);
});
