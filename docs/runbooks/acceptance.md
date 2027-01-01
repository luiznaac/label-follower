# Acceptance runbook — label-follower

Bootstrap-only runbook for the `self-served-acceptance` runner. It boots MySQL, the in-repo
Spotify stub, the Spring Boot API and the Vite SPA on this project's port block (`mysql` 8122,
`api` 8120, `web` 8121; the stub takes 8124), then tears them down. The validation manifest is
[`docs/acceptance/dependency-smoke.json`](../acceptance/dependency-smoke.json). Assertions live in
the manifest, never here; the runner owns its browser, so nothing here boots one.

## Setup prose

- **Clean-checkout prerequisites**: Docker with a reachable daemon, a JDK 17+ for the Gradle
  wrapper, and Node 22 with npm. The `web` build installs the SPA's dependencies with `npm ci`;
  run it through the salgadinhos sandbox
  (`node <salgadinhos>/adapters/sandbox/run.mjs --stack node --workspace <repo> -- npm --prefix frontend ci`)
  when the host must stay untouched.
- **Clean database**: the `mysql` build runs `down -v`, so every run starts from an empty database
  and the seed below is applied exactly once. A leftover volume would otherwise keep a prior run's
  labels and turns "new track" into "nothing new".
- **Isolated compose project**: every compose command uses `-p label-follower-acceptance` so the
  run never clobbers the developer's default-project MySQL volume. The host port is still 8122,
  so a running dev stack must be stopped first (see "Port contention").
- **Offline Spotify**: the API's Spotify endpoints point at the in-repo stub
  (`scripts/spotify-stub.mjs`) through `SPOTIFY_AUTH_URI` and `SPOTIFY_API_URI`, and the SPA's
  consent redirect points at the stub through `VITE_SPOTIFY_AUTHORIZE_URL`. The stub accepts the
  single dev-only credential pair `5a5af3ea4d104213872ebff79136fcda` /
  `dev-spotify-client-secret`, supplied as `SPOTIFY_CLIENT_SECRET`; no real Spotify app, account or
  network is needed. Live Spotify still needs the real secret — the fixture only works against the
  stub. Fault fixtures are baked at startup through `SPOTIFY_STUB_FIXTURES`, a JSON array of ordered
  one-shot triggers (empty by default); there is no runtime control endpoint — see the stub header
  for the fixture names and options.
- **Migrations + seed**: `./gradlew migrate` applies the Flyway schema before the API boots.
  The API's `ready` probe then applies `docs/acceptance/fixtures/seed.sql`, an idempotent fixture
  that records one Monstercat track as already known, so a consolidate run finds the stub's second
  Monstercat release as new and exercises playlist creation. The explorer journey uses the
  separate NCS label, so the two journeys do not consume each other's tracks.
- **SPA / API wiring**: the Vite dev server proxies `/api/*` to the API, stripping the prefix
  (`frontend/vite.config.ts`); `VITE_API_TARGET` overrides the target, `FRONTEND_DEV_PORT` the bind
  port (strict — a taken port fails instead of auto-incrementing), and
  `VITE_SPOTIFY_REDIRECT_URI` must match the served origin so the stub's redirect lands back on the
  SPA.
- **Port contention**: ports 8122 / 8120 / 8121 / 8124 must be free — a running `docker compose up`,
  `npm run be:run`, `npm run fe:dev`, or another repo's stack holds them. Stops are port-scoped
  (`fuser -k`), so teardown never kills another checkout.

## mysql

| | |
|---|---|
| start | `docker compose -p label-follower-acceptance -f backend/docker-compose.yml up -d mysql` |
| ready | `docker compose -p label-follower-acceptance -f backend/docker-compose.yml exec -T mysql mysqladmin ping -h 127.0.0.1` |
| port  | `8122` |
| stop  | `docker compose -p label-follower-acceptance -f backend/docker-compose.yml down -v` |
| build | `docker compose -p label-follower-acceptance -f backend/docker-compose.yml down -v` |
| env   | `MYSQL_PORT=8122` |
| cwd   | `.` |

## spotify-stub

| | |
|---|---|
| start | `node scripts/spotify-stub.mjs` |
| ready | `curl -fsS http://127.0.0.1:8124/health` |
| port  | `8124` |
| stop  | `fuser -k 8124/tcp \|\| true` |
| build | — |
| env   | `SPOTIFY_STUB_PORT=8124`<br>`SPOTIFY_STUB_FIXTURES=` |
| cwd   | `.` |

## api

| | |
|---|---|
| start | `./gradlew --no-daemon migrate && ./gradlew --no-daemon bootRun` |
| ready | `curl -fsS http://127.0.0.1:8120/health/internal && docker compose -p label-follower-acceptance -f docker-compose.yml exec -T mysql mysql -uroot labelfollower < ../docs/acceptance/fixtures/seed.sql` |
| port  | `8120` |
| stop  | `fuser -k 8120/tcp \|\| true` |
| build | `./gradlew --no-daemon classes` |
| env   | `MYSQL_HOST=localhost`<br>`MYSQL_PORT=8122`<br>`MYSQL_USER=root`<br>`MYSQL_PASSWORD=`<br>`KTOR_PORT=8120`<br>`TELEMETRY_CONSOLE=true`<br>`SPOTIFY_CLIENT_SECRET=dev-spotify-client-secret`<br>`SPOTIFY_AUTH_URI=http://127.0.0.1:8124/api/token`<br>`SPOTIFY_API_URI=http://127.0.0.1:8124`<br>`CATALOG_WINDOW_ROLLING=P10Y` |
| cwd   | `backend` |

## web

| | |
|---|---|
| start | `npm run dev` |
| ready | `curl -fsS http://127.0.0.1:8121/` |
| port  | `8121` |
| stop  | `fuser -k 8121/tcp \|\| true` |
| build | `npm ci` |
| env   | `FRONTEND_DEV_PORT=8121`<br>`VITE_API_TARGET=http://localhost:8120`<br>`VITE_SPOTIFY_AUTHORIZE_URL=http://127.0.0.1:8124/authorize`<br>`VITE_SPOTIFY_REDIRECT_URI=http://127.0.0.1:8121/callback` |
| cwd   | `frontend` |
