# label-follower

Keep up with the record labels you follow on Spotify: label-follower finds new tracks they've released and builds a Spotify playlist out of them automatically, instead of you checking each label's page by hand.

![label-follower Seguir um selo screen showing the track input, the resolved label signature to follow and the followed-labels table](docs/assets/primary-screen.png)

## Quickstart

JDK 17, Node 22 and Docker (for MySQL), plus a Spotify app client secret and Soundeo credentials — copy [`.env.example`](.env.example) to `.env` and fill it in; the [Spotify app runbook](docs/runbooks/spotify-app.md) covers the Spotify app and its redirect URI, and the [Soundeo runbook](docs/runbooks/soundeo.md) covers the Soundeo session credentials and base-URI override.

```bash
npm run setup
docker compose -f backend/docker-compose.yml up -d mysql
npm run be:run
npm run fe:dev
```

The API serves `http://localhost:8120` and the SPA `http://127.0.0.1:8123`. The dev server proxies `/api/*` to the API with the prefix stripped, so the browser sees one origin and the backend needs no CORS config.

### Ports

| Role | Host port | What |
|---|---|---|
| `api` | 8120 | Spring Boot backend — `http://localhost:8120` |
| `web` | 8121 | combined image: nginx serving the SPA + `/api` proxy — `http://localhost:8121` |
| `mysql` | 8122 | MySQL, host side (`docker compose port mysql 3306` reports it) |
| `frontend-dev` | 8123 | Vite dev server — `http://127.0.0.1:8123` |

Container-internal ports stay fixed (API `8080`, web `8081`, MySQL `3306`); only the host side uses the block. The committed record is [`.salgadinhos/ports.json`](.salgadinhos/ports.json).

## Checks

```bash
npm run be:check
npm run be:unit
npm run be:integration
npm run be:test
npm run fe:typecheck
npm run fe:lint
npm run fe:test
npm run fe:build
npm run check
node --test tools/dependabot/*.test.mjs
node --test scripts/*.test.mjs
```

`npm run check` is the canonical all-checks command: backend detekt and the test suite, the frontend typecheck, lint and tests, then the production build. `npm run be:check`, `npm run be:integration` and `npm run be:test` need Docker for Testcontainers; `npm run be:unit` is the Docker-free lane. `node --test tools/dependabot/*.test.mjs` covers the vendored dependency-update policy under `tools/dependabot/`; `node --test scripts/*.test.mjs` covers the in-repo Spotify and Soundeo stubs used by offline acceptance.

## How it fits

The backend owns the Spotify integration, the label and track store, and the playlist build; the SPA is a thin browser client over its HTTP API. Their one shared contract is the wire shape, mirrored by hand in `frontend/src/api/types.ts`. Start at the [code map](docs/code-map.md) for the modules and the seams a change crosses.

## Limits

- **Single-user, no-auth API.** The API has no authentication and serves one connected Spotify account and one label store. Run it on loopback or a private network, or add authentication at the reverse proxy — never expose it publicly as-is. Every endpoint — including the Spotify status/exchange/disconnect, follow, candidate and consolidate endpoints — is reachable by anyone who can reach the API.
- **Plaintext refresh token at rest.** The connected Spotify refresh token is stored unencrypted in the `spotify_account` row in MySQL; anyone who can read that database, its volume or its backups can act as the connected Spotify account. This is accepted for single-user self-hosting — protect the database accordingly.
- **Public client ID.** The Spotify app client ID is public and committed in `backend/src/main/resources/application.properties`; it is not a secret. Only the client secret is secret and supplied as an environment variable.
- Live Spotify needs a real app client secret — it rejects a fake value. Offline acceptance does not: the [acceptance runbook](docs/runbooks/acceptance.md) points the API at the in-repo Spotify stub, which accepts a dev-only fixture secret.
- Soundeo lookup runs through an authenticated Soundeo web session: `SOUNDEO_EMAIL` and `SOUNDEO_PASSWORD` come from the environment with no defaults, and a missing or rejected credential fails a Soundeo run loudly with `soundeo_unavailable` before any track is touched. The lookup reads Soundeo's search-results page at human ~1 request/second pacing (knowingly crossing robots.txt's `/search` disallow for a single-user human-paced lookup); `SOUNDEO_BASE_URI` overrides the base URL for a local stub. See the [Soundeo runbook](docs/runbooks/soundeo.md).
- The Spotify app, its redirect URI and the client secret are a manual third-party setup — see the [Spotify app runbook](docs/runbooks/spotify-app.md).
- **One playlist per label, no unfollow.** Consolidate creates and updates playlists on the Spotify account the backend holds, so only that account can consolidate; there is no unfollow, playlist rename or second playlist per label, and a manually deleted label playlist comes back with only the newly discovered tracks. The [domain glossary](CONTEXT.md) defines **Label playlist** and **New track**.
- The UI is dark-only, so the primary screenshot is a dark-theme capture; there is no light theme to capture.
- The repo description, topics and social preview are a one-time page setup; the social preview is a manual upload from the same screenshot — see the [repo page runbook](docs/runbooks/repo-page.md).
- Dependabot auto-merge needs two repository settings this repo does not encode: native auto-merge enabled, and a ruleset requiring at least one status check (`backend` and `frontend`). Until both exist the workflow holds every PR; see [docs/code-map.md](docs/code-map.md) → Dependabot auto-merge.

## Docs

- [Repository conventions](AGENTS.md) — open it when you need the repo layout, tooling and cross-cutting rules.
- [Domain glossary](CONTEXT.md) — open it when a term (label, follow, new track, label playlist) needs a precise meaning.
- [Code map](docs/code-map.md) — open it when you need the modules, seams and entry points.
- [Backend conventions](backend/AGENTS.md) — open it before changing the Kotlin service.
- [Frontend conventions](frontend/AGENTS.md) — open it before changing the SPA.
- [Backend coding standards](backend/CODING_STANDARDS.md) — open it when a Kotlin idiom is not enforced by detekt.
- [Frontend coding standards](frontend/CODING_STANDARDS.md) — open it when a React idiom is not enforced by Biome or tsc.
- [Observability contract](backend/docs/observability.md) — open it before adding or changing anything that emits telemetry.
- [Spotify app runbook](docs/runbooks/spotify-app.md) — open it when creating the Spotify app, setting the redirect URI or rotating the client secret.
- [Soundeo runbook](docs/runbooks/soundeo.md) — open it when configuring the Soundeo session credentials, overriding the base URI or checking the lookup's posture.
- [Acceptance runbook](docs/runbooks/acceptance.md) — open it to boot the stack offline (MySQL, Spotify stub, Soundeo stub, API, SPA) for the [dependency-smoke manifest](docs/assets/dependency-smoke.json).
- [Repo page runbook](docs/runbooks/repo-page.md) — open it when the description, topics or social preview need to follow the primary screen.
- [Decision records](docs/adr/) — open them when a hard-to-reverse choice needs its rationale.

## Related projects

- [chameidor](https://github.com/luiznaac/chameidor) — the multi-module Ktor backend sibling.
- [portfolio-2](https://github.com/luiznaac/portfolio-2) — the portfolio app on the same family stack.
- [shougong](https://github.com/luiznaac/shougong) — the monorepo shape this layout follows.
- [salgadinhos](https://github.com/luiznaac/salgadinhos) — the family tooling and documentation standard.
