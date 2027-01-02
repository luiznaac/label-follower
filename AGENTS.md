# AGENTS.md — label-follower monorepo

Development guidelines for anyone (human, agent, or tool) working in this repository.

Surfaces: **HTTP + Browser**. The backend serves the HTTP API; the SPA is the browser surface. Boot and check commands live in [README.md](README.md); the app entry points live in [docs/code-map.md](docs/code-map.md).

Two projects, one repo (layout borrowed from [shougong](https://github.com/luiznaac/shougong/blob/master/AGENTS.md)):

- **`backend/`** — the Kotlin / Spring Boot service (plain Spring MVC, single Gradle module). Backend tasks run through the Gradle wrapper in `backend/`. Architecture, conventions and rules for evolving it are in [backend/AGENTS.md](backend/AGENTS.md) — read that before touching `backend/`. It is deliberately *not* the multi-module Ktor shape of the other repos in this family; don't "upgrade" it.
- **`frontend/`** — the React / Vite SPA. Frontend scripts run through the root shims (`npm run fe:*`). Details in [frontend/AGENTS.md](frontend/AGENTS.md).

## Code map

- [`docs/code-map.md`](docs/code-map.md)

## Cross-cutting rule

`frontend/src/api/types.ts` is a hand-maintained mirror of the backend DTOs — the JSON shapes the controllers in `backend/.../api/` return, including `models/Track.kt` where returned directly, the snake_case `/health` contract, the RFC 9457 ProblemDetail error body and the consolidation and candidate DTOs. Any change to a request/response shape on one side must update the other in the same commit. There is no codegen.

## Conventions

- The SPA always calls `/api/*`; the Vite dev server proxies it to the backend and strips the prefix. Same-origin from the browser, so the backend has no CORS config — keep it that way.
- Spotify user auth for `POST /consolidate` starts in the browser (Authorization Code + PKCE); the backend exchanges the code and holds the login. The Spotify app needs the dev redirect URI registered — see the [Spotify app runbook](docs/runbooks/spotify-app.md).

## Acceptance

Surface: **HTTP + Browser**. The dependency-smoke manifest is
[`docs/assets/dependency-smoke.json`](docs/assets/dependency-smoke.json); the bootstrap-only
run story is [docs/runbooks/acceptance.md](docs/runbooks/acceptance.md), which boots MySQL, the
in-repo Spotify stub ([`scripts/spotify-stub.mjs`](scripts/spotify-stub.mjs)), the in-repo Soundeo
stub ([`scripts/soundeo-stub.mjs`](scripts/soundeo-stub.mjs)), the API and the SPA on the project's
ports without a real Spotify app or network.

## Releases

A merge to `master` never publishes. A release is a deliberate `v*` tag cut on an explicit maintainer instruction through the family's [`create-release`](https://github.com/luiznaac/salgadinhos/blob/master/skills/create-release/SKILL.md) flow, which ships its own `release.sh`; `.github/workflows/docker-publish.yml` publishes the image only on that tag, and the curated history lives on the [Releases page](https://github.com/luiznaac/label-follower/releases).

## Config & secrets

Env vars and their dev fixtures: [`.env.example`](.env.example) is the reference; the gitignored `.env` supplies them locally and is loaded into the backend run. Live Spotify still needs the real client secret; the acceptance stub accepts a dev-only fixture (`dev-spotify-client-secret`) and is reached by overriding `SPOTIFY_AUTH_URI`/`SPOTIFY_API_URI` — see the [acceptance runbook](docs/runbooks/acceptance.md). The single secrets doc is `docs/secrets.md` in the salgadinhos repo.

## Documentation

- [Family documentation standard](https://github.com/luiznaac/salgadinhos/blob/master/docs/documentation-standard.md) — the README and doc-set contract this repo follows.
- [refresh-docs skill](https://github.com/luiznaac/salgadinhos/blob/master/skills/refresh-docs/SKILL.md) — run its audit when a change hits the standard's change-kind matrix.
