// Guards the committed dependency-smoke manifest (docs/assets/dependency-smoke.json).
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

const MANIFEST_URL = new URL("../docs/assets/dependency-smoke.json", import.meta.url);
const manifest = JSON.parse(readFileSync(MANIFEST_URL, "utf8"));
const runbookText = readFileSync(
  new URL(`../${manifest.runbook}`, import.meta.url),
  "utf8",
);
const seedText = readFileSync(
  new URL("../docs/assets/seed.sql", import.meta.url),
  "utf8",
);

const REQUIRED_HTTP_INTENTS = [
  "health-internal",
  "follow-malformed-400",
  "follow-unknown-404",
  "follow-resolve-ncs",
  "follow-resolve-ncs-link",
  "follow-ncs-label",
  "follow-ncs-refollow",
  "followed-list",
  "retired-track-404",
  "retired-introspect-catalog-404",
  "retired-introspect-discover-404",
  "consolidate-not-connected-401",
  "connect-spotify-exchange",
  "consolidate-revoked-credential-401",
  "status-after-revocation",
  "reconnect-spotify-exchange",
  "consolidate-partial-failure-502",
  "consolidate-resume-open-run",
  "consolidate-rerun-no-new",
  "candidate-confirm-vault",
  "consolidate-append-on-new",
  "candidate-confirm-arcane",
  "consolidate-deleted-playlist-recovery",
  "consolidate-after-recovery-rerun",
  "soundeo-unconfigured-run-409",
  "soundeo-config-duplicate-400",
  "soundeo-config-unknown-playlist-400",
  "disconnect-spotify",
];
const REQUIRED_BROWSER_INTENTS = [
  "dashboard-title",
  "dashboard-spotify-status",
  "consolidate-open",
  "consolidate-connect",
  "consolidate-connected",
  "consolidate-revoked-401",
  "consolidate-reconnect",
  "label-candidates-open",
  "label-candidates-confirm",
  "label-candidates-pending-count",
  "consolidate-open-after-candidates",
  "consolidate-failed-row",
  "consolidate-failed-message",
  "consolidate-success-rows",
  "consolidate-run",
  "consolidate-no-new-row",
  "label-candidates-reopen",
  "label-candidates-select",
  "label-candidates-bulk-reject",
  "follow-open",
  "follow-fill-input",
  "follow-resolve",
  "follow-confirm",
  "follow-followed-row",
  "follow-refill",
  "follow-reresolve",
  "soundeo-open",
  "soundeo-unconfigured-hint",
  "soundeo-modal-open",
  "soundeo-fill-source",
  "soundeo-fill-in",
  "soundeo-fill-out",
  "soundeo-save",
  "soundeo-configured-summary",
  "soundeo-run",
  "soundeo-board-in-link",
  "soundeo-board-out-row",
  "soundeo-unresolved-tray",
  "consolidate-conflict-open",
  "consolidate-conflict-hold",
  "consolidate-conflict-tab-open",
  "consolidate-conflict-tab",
];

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

test("the manifest runs HTTP intents in order before the Browser journey", () => {
  const ids = manifest.intents.map((intent) => intent.id);
  for (const id of REQUIRED_HTTP_INTENTS) {
    assert.ok(ids.includes(id), `missing HTTP intent ${id}`);
  }
  for (const id of REQUIRED_BROWSER_INTENTS) {
    assert.ok(ids.includes(id), `missing Browser intent ${id}`);
  }

  const positions = ids.map((id) => manifest.intents.findIndex((intent) => intent.id === id));
  const httpPositions = REQUIRED_HTTP_INTENTS.map((id) => positions[ids.indexOf(id)]);
  assert.deepEqual(
    httpPositions,
    [...httpPositions].sort((a, b) => a - b),
    "the HTTP intents must keep their documented order",
  );
  const firstBrowser = manifest.intents.findIndex((intent) => intent.surface === "Browser");
  for (const position of httpPositions) {
    assert.ok(position < firstBrowser, "HTTP intents must run before Browser intents");
  }

  for (const id of REQUIRED_HTTP_INTENTS) {
    const intent = manifest.intents.find((candidate) => candidate.id === id);
    assert.equal(intent.surface, "HTTP", `${id} must be HTTP`);
    assert.equal(typeof intent.anchor?.method, "string", `${id} needs anchor.method`);
    assert.match(intent.anchor?.path ?? "", /^\/api\//, `${id} path must go through /api`);
    assert.equal(typeof intent.expect?.status, "number", `${id} needs expect.status`);
  }
});

test("the acceptance runbook keeps its boot order and injects the acceptance config", () => {
  const order = ["mysql", "spotify-stub", "soundeo-stub", "api", "web"].map((service) =>
    runbookText.indexOf(`## ${service}`),
  );
  assert.ok(
    order.every((index, position) => index !== -1 && (position === 0 || index > order[position - 1])),
    "runbook services must appear in boot order mysql -> spotify-stub -> soundeo-stub -> api -> web",
  );
  assert.match(runbookText, /CATALOG_WINDOW_ROLLING=P10Y/);
  assert.match(runbookText, /SOUNDEO_BASE_URI=http:\/\/127\.0\.0\.1:8125/);
  for (const fixture of [
    "SOUNDEO_STUB_PORT=8125",
    "SOUNDEO_STUB_UNPARSEABLE_QUERIES=[\"Broken Lookup Broken Artist\"]",
    "SOUNDEO_EMAIL=dev-soundeo@example.test",
    "SOUNDEO_PASSWORD=dev-soundeo-password",
  ]) {
    assert.ok(runbookText.includes(fixture), `runbook must inject ${fixture}`);
  }
  const fixtures = /SPOTIFY_STUB_FIXTURES=(.+)/.exec(runbookText)?.[1] ?? "";
  assert.ok(fixtures.trim() !== "", "SPOTIFY_STUB_FIXTURES must arm the fault fixtures");
  for (const fixture of [
    "refresh-invalid-grant",
    "playlist-add-fail",
    "playlist-add-hold",
    "playlist-gone",
  ]) {
    assert.ok(fixtures.includes(fixture), `runbook fixtures must arm ${fixture}`);
  }
  assert.match(runbookText, /409/, "runbook must document the 409 conflict evidence");
  assert.match(runbookText, /integration/i, "runbook note must name the integration lane");
});

test("the acceptance seed is idempotent and pre-loads the new schema fixtures", () => {
  for (const needle of [
    "Fixture Label",
    "Fixture Label Vault",
    "Arcane Single",
    "Fixture Label Encore",
    "INSERT INTO label_candidate",
    "album-fixture-3",
    "album-arcane-1",
    "album-fixture-4",
    "album-reject-1",
    "USFIX2300001",
    "CAMON2300001",
  ]) {
    assert.ok(seedText.includes(needle), `seed must contain ${needle}`);
  }
  const sql = seedText
    .split("\n")
    .filter((line) => !line.trimStart().startsWith("--"))
    .join("\n");
  const inserts = (sql.match(/INSERT INTO/g) ?? []).length;
  const guards = (sql.match(/NOT EXISTS/g) ?? []).length;
  assert.ok(inserts > 0, "seed must insert fixtures");
  assert.equal(inserts, guards, "every seed insert needs a NOT EXISTS idempotency guard");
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
