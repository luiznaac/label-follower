# Code map

Module → key files → seam index for the label-follower monorepo, plus the app entry points. The two stack lanes carry their own detailed maps; this root map indexes them and covers the pieces that sit outside a lane. Vocabulary: **module**, **interface**, **seam**, **adapter**.

## Lanes

### `backend/` — Kotlin / Spring Boot service
**Purpose**: the HTTP API, the label/track store and the Spotify integration that discovers new tracks and builds playlists.
**Map**: [`backend/docs/code-map.md`](../backend/docs/code-map.md)
**Seam(s)**: the usecase ports (`OurInfoGateway`, `TrackRecordingGateway`, `UnitOfWork`, `ExternalInfoGateway`, `UserInfoGateway`, `AuthGateway`, `PlaylistRunGateway`, `TrackSearchGateway`, `SoundeoCheckStore`) separate business logic from persistence and Spotify; `TrackRecorder` is the single recording write path; the lane map holds the per-package detail and the layering guard.

### `frontend/` — React / Vite SPA
**Purpose**: the browser screens — dashboard, follow a label, consolidation, candidate confirmation, Soundeo and the Spotify OAuth callback — over the backend's HTTP API.
**Map**: [`frontend/docs/code-map.md`](../frontend/docs/code-map.md)
**Seam(s)**: `api/` is the only HTTP boundary, `pages/` owns the routed screens, `lib/isrc.ts` is the one ISRC validation and `lib/trackInput.ts` the ISRC/Spotify-track-link parser; the lane map holds the per-module detail.

## Cross-cutting

### Wire contract — `frontend/src/api/types.ts` ↔ backend DTOs
**Purpose**: the one contract the two lanes share.
**Files**: `frontend/src/api/types.ts`, `backend/src/main/kotlin/com/rafaelfo/labelfollower/models/LabelCandidate.kt`, `backend/src/main/kotlin/com/rafaelfo/labelfollower/models/TrackInput.kt`, `backend/src/main/kotlin/com/rafaelfo/labelfollower/api/*Controller.kt` (including `LabelFollowerController.kt` for the camelCase follow DTOs)
**Seam(s)**: **DTO mirror** — a request or response shape change edits both sides in the same commit; there is no codegen. The wire shape is camelCase except the snake_case health contract. Error responses are the RFC 9457 ProblemDetails shape (`api/types.ts` `ProblemDetail`) with the bounded `code` extension; the 502 `partial_failure` body carries the consolidation `outcomes` extension.

### Deploy — the combined image
**Purpose**: ship the backend jar and the built SPA together behind nginx.
**Files**: `Dockerfile`, `deploy/entrypoint.sh`, `deploy/nginx.conf.template`, `deploy/supervisord.conf`, `docker-compose.yml`
**Seam(s)**: **Migration before boot** (`deploy/entrypoint.sh`) runs the standalone migrator, then starts supervisord; **proxy seam** (`deploy/nginx.conf.template`) serves the SPA and strips `/api` before forwarding to the jar.

### Root tooling — shims and gates
**Purpose**: one command surface at the repo root and the checks CI and pre-commit run.
**Files**: `package.json`, `.pre-commit-config.yaml`, `.github/workflows/ci.yml`, `.github/workflows/docker-publish.yml`, `.github/release.yml`, `docker-compose.yml`
**Seam(s)**: **script shims** (`package.json`) delegate to the lane commands (`be:*`, `fe:*`, `check`); **checks seam** (`.pre-commit-config.yaml`) scopes detekt, typecheck and the lane test commands by path; **release seam** (`docker-publish.yml` + the `create-release` skill's bundled `release.sh`) builds the image with `push: false` on pull requests and publishes immutable semver/short-SHA tags, moving `latest` only on a `v*` release tag cut through the family's `create-release` flow (see [AGENTS.md](../AGENTS.md)) — never on a merge; the curated history lives on the [Releases page](https://github.com/luiznaac/label-follower/releases).

### Dependabot auto-merge — vendored policy and workflow
**Purpose**: let patch, minor and dev-dependency Dependabot PRs merge themselves once the required checks pass, while majors and security updates keep a human.
**Files**: `.github/workflows/dependabot-auto-merge.yml`, `tools/dependabot/decide-auto-merge.mjs`, `tools/dependabot/checks.mjs`, `tools/dependabot/decide-auto-merge.test.mjs`, `tools/dependabot/checks.test.mjs`
**Seam(s)**: **policy seam** — `decideAutoMerge(meta)` returns `merge`/`hold` with a reason and is the one decision; `classifySecurity` reads the family's `security-updates` group; the workflow runs its CLI under `pull_request_target`, checking out the base branch only, and enables `gh pr merge --auto` only on `merge`. The modules and their tests are hand-vendored from `salgadinhos` (`tools/dependabot/`), which stays the single canonical source; the workflow is a hand-made copy of the salgadinhos canonical, because `family-propagate.json` rejects workflow destinations, and a cross-repo `uses` cannot work (salgadinhos is private, this repo is public; GitHub only lets a public repo call a public repo's reusable workflow). The roll-out ([iac#579](https://github.com/luiznaac/iac/issues/579)) registers the family-propagate artifact; the end-to-end proof (a patch/minor PR auto-merges, a major or security PR holds) runs after the two repository settings below, tracked by [iac#577](https://github.com/luiznaac/iac/issues/577). The required-check count is read from the branch rulesets API, so opting in means a ruleset with `required_status_checks` (not classic branch protection) plus native auto-merge enabled.

### Acceptance surface — offline dependency smoke
**Purpose**: prove the dashboard, follow, consolidation (orphan resurfacing, append-on-new, rerun no-op and deleted-playlist recovery into the persistent **Label playlist**), candidate, Soundeo check and two-tab conflict journeys offline so a dependency update can be regression-gated.
**Files**: `docs/assets/dependency-smoke.json`, `docs/runbooks/acceptance.md`, `docs/assets/seed.sql`, `scripts/spotify-stub.mjs`, `scripts/spotify-stub.test.mjs`, `scripts/soundeo-stub.mjs`, `scripts/soundeo-stub.test.mjs`, `scripts/dependency-smoke.test.mjs`
**Seam(s)**: **stub seam** — `spotify.authUri`/`spotify.apiUri` (`SPOTIFY_AUTH_URI`/`SPOTIFY_API_URI`) and the SPA's `VITE_SPOTIFY_AUTHORIZE_URL` redirect the backend and the consent button at the in-repo Spotify stub, while `SOUNDEO_BASE_URI` points the Soundeo adapter at the in-repo Soundeo stub (login form, `snd` session cookie, fixture search pages and armed unparseable queries); the runbook boots mysql, both stubs, the API and the SPA, and the API ready probe applies the idempotent seed. The Spotify stub serves the fixture catalog (expanded with the releases candidate confirmations unlock) and startup-baked one-shot faults (`refresh-invalid-grant`, `playlist-add-fail`, `playlist-add-hold`, `playlist-gone`, `quota-exceeded`). `scripts/dependency-smoke.test.mjs` checks the committed manifest structurally and against `~/.agents/browser/schema.mjs` (`validateManifest`) when the shared capability is installed, and guards the HTTP-before-Browser intent order (including the Soundeo HTTP and Browser intents), the runbook's boot order/fixture env/409 note and the seed's idempotent preloads.

## Entry points

- `backend/src/main/kotlin/com/rafaelfo/labelfollower/application/Boot.kt` — Spring Boot `main()`; component-scans the whole package.
- `backend/src/main/kotlin/com/rafaelfo/labelfollower/config/migration/Migrator.kt` — standalone `main()`; applies the Flyway migrations, run by `deploy/entrypoint.sh`.
- `frontend/src/main.tsx` — mounts React with the QueryClient and the browser router.
- `frontend/src/App.tsx` — the route table (`/`, `/follow`, `/consolidate`, `/candidates`, `/soundeo`, `/callback`).
- `deploy/entrypoint.sh` — container boot: migrate, render the nginx config, start supervisord.
- `deploy/supervisord.conf` — runs the API jar and nginx in one image.
- `docker-compose.yml` — the local full stack (app image + MySQL) and the host port block.
