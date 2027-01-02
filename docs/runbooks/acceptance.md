# Acceptance runbook — label-follower

Bootstrap-only runbook for the `self-served-acceptance` runner. It boots MySQL, the in-repo
Spotify stub, the in-repo Soundeo stub, the Spring Boot API and the Vite SPA on this project's
port block (`mysql` 8122, `api` 8120, `web` 8121; the Spotify stub takes 8124, the Soundeo stub
8125), then tears them down. The validation manifest is
[`docs/assets/dependency-smoke.json`](../assets/dependency-smoke.json). Assertions live in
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
- **Offline Soundeo**: the API's Soundeo session points at the in-repo Soundeo stub
  (`scripts/soundeo-stub.mjs`) through `SOUNDEO_BASE_URI`, with the dev-only fixture credentials
  `dev-soundeo@example.test` / `dev-soundeo-password` supplied as `SOUNDEO_EMAIL` /
  `SOUNDEO_PASSWORD`. The stub logs in through the login form, sets the `snd` session cookie and
  answers the fixture search queries with a `tracklist` page: the default fixture rows answer
  `One Night Technogen` with a row linking `/track/fixture-1.html`, and the runbook arms
  `SOUNDEO_STUB_UNPARSEABLE_QUERIES` with `Broken Lookup Broken Artist` so that query returns an
  unparseable page instead of rows and the track lands in the unresolved tray.
- **Soundeo journey fixtures**: the Soundeo Browser intents follow the follow journey, after the
  Spotify account is reconnected by the Browser consent step; they drive the modal configuration,
  the run and the result board, and the two-tab conflict journey runs after them. The Spotify stub
  serves the three fixture playlists the modal resolves — source `pick` (`4pX2kL9sQe7mN1vT8wYb3C`)
  carrying
  `One Night`/Technogen, `Missing Song`/Other Artist and `Broken Lookup`/Broken Artist, in-Soundeo
  destination `in soundeo` (`7rB5nM3dF6hJ2kP9xQwZ4e`) and not-in-Soundeo destination
  `not in soundeo` (`2sW8cV4gT1yH6uJ3zXaN7m`) — and the Soundeo stub serves the linked
  `/track/fixture-1.html` page.
- **Offline Spotify**: the API's Spotify endpoints point at the in-repo stub
  (`scripts/spotify-stub.mjs`) through `SPOTIFY_AUTH_URI` and `SPOTIFY_API_URI`, and the SPA's
  consent redirect points at the stub through `VITE_SPOTIFY_AUTHORIZE_URL`. The stub accepts the
  single dev-only credential pair `5a5af3ea4d104213872ebff79136fcda` /
  `dev-spotify-client-secret`, supplied as `SPOTIFY_CLIENT_SECRET`; no real Spotify app, account or
  network is needed. Live Spotify still needs the real secret — the fixture only works against the
  stub. Fault fixtures are baked at startup through `SPOTIFY_STUB_FIXTURES`, a JSON array of ordered
  one-shot triggers; there is no runtime control endpoint — see the stub header for the fixture
  names and options.
- **Armed fixtures**: the served fixture list runs the whole HTTP and Browser journey in order.
  Two `refresh-invalid-grant` triggers are scoped to exchanged refresh tokens `dev-refresh-token-1`
  and `dev-refresh-token-3` (the first and third consent exchanges): each makes that exchange mint
  a short-lived token so the next consolidation refreshes and receives `invalid_grant`, while the
  second exchange between them stays long-lived for the HTTP `502` step. One `playlist-add-fail`
  trigger is scoped to `Monstercat` (HTTP partial failure; the next consolidation resumes the open
  run and succeeds with no fault left). One `playlist-add-fail` trigger is scoped to
  `Fixture Label Encore` (the Browser failed row on the Encore release; the resume succeeds with no
  fault left). One `playlist-gone` trigger is scoped to the `Fixture Label` playlist and the Arcane
  track `USARC2300001`: the add for that newly unlocked release returns 404 so the backend
  recreates a fresh Fixture Label playlist with only the newly discovered track.
  One `playlist-add-hold` trigger is scoped to `Follow Fixture` and holds 12 s so a second tab
  collides with tab 1's in-flight run consolidating the Follow Fixture release.
- **Stub fixture catalog**: besides `Monstercat` and `NCS`, the stub serves `Fixture Label` with a
  known release (`USFIX2300001`) and an unknown release (`USFIX2300002`), the
  `Fixture Label Vault` release (`USFIX2300003`), the `Arcane Music` release (`USARC2300001`), the
  `Fixture Label Encore` release (`USFIX2300004`), and `Follow Fixture` with `USFLW2300001` for the
  Browser follow journey. Each catalog label carries its own credited artist so the persisted
  artist roster only surfaces that label's own albums.
- **Migrations + seed**: `./gradlew migrate` applies the Flyway schema before the API boots.
  The API's `ready` probe then applies `docs/assets/seed.sql`, an idempotent fixture
  for the new schema (display names, aliases, owners and copyrights) that records one Monstercat
  track and one Fixture Label track as already known but never delivered (orphans that resurface
  into each label's first playlist on the first consolidation), plus four pending candidates for
  the candidate table in deterministic id order. The HTTP journey confirms candidate 1 (Vault) to
  unlock the release appended to Fixture Label's existing label playlist, then candidate 2 (Arcane)
  to unlock the release whose add hits the armed `playlist-gone` 404 and recreates the playlist;
  between and after those runs, reruns report nothing new. The Browser candidate table confirms
  candidate 3 (Encore) to unlock the failed-row/resume release and rejects candidate 4 (Reject
  Label) in bulk. The HTTP follow journey resolves and follows the separate NCS label (signature
  only; its two catalog tracks stay unrecorded and are delivered on the first consolidation), and
  the Browser follow journey follows the separate `Follow Fixture` label, consolidated last in the
  two-tab conflict journey, so the journeys do not consume each other's tracks.
- **SPA / API wiring**: the Vite dev server proxies `/api/*` to the API, stripping the prefix
  (`frontend/vite.config.ts`); `VITE_API_TARGET` overrides the target, `FRONTEND_DEV_PORT` the bind
  port (strict — a taken port fails instead of auto-incrementing), and
  `VITE_SPOTIFY_REDIRECT_URI` must match the served origin so the stub's redirect lands back on the
  SPA.
- **Port contention**: ports 8122 / 8120 / 8121 / 8124 / 8125 must be free — a running `docker compose up`,
  `npm run be:run`, `npm run fe:dev`, or another repo's stack holds them. Stops are port-scoped
  (`fuser -k`), so teardown never kills another checkout.

## Conflict (`409`) evidence

The sequential HTTP intent driver cannot hold one request open while issuing a second, so the
exact `409 conflict` ProblemDetail status and body are proven in the integration lane's full-stack
consolidation spec (issue #160), not as an HTTP intent here. The user-facing conflict message is
still proven in this run by the two-tab Browser intent (`consolidate-conflict-tab`): tab 1's
add-items response is held by the stub while tab 2 clicks consolidate and renders
"Já existe uma consolidação em andamento.".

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
| env   | `SPOTIFY_STUB_PORT=8124`<br>`SPOTIFY_STUB_FIXTURES=[{"fixture":"refresh-invalid-grant","refreshToken":"dev-refresh-token-1"},{"fixture":"refresh-invalid-grant","refreshToken":"dev-refresh-token-3"},{"fixture":"playlist-add-fail","label":"Monstercat"},{"fixture":"playlist-add-fail","label":"Fixture Label Encore"},{"fixture":"playlist-gone","label":"Fixture Label","track":"USARC2300001"},{"fixture":"playlist-add-hold","label":"Follow Fixture","holdMs":12000}]` |
| cwd   | `.` |

## soundeo-stub

| | |
|---|---|
| start | `node scripts/soundeo-stub.mjs` |
| ready | `curl -fsS http://127.0.0.1:8125/health` |
| port  | `8125` |
| stop  | `fuser -k 8125/tcp \|\| true` |
| build | — |
| env   | `SOUNDEO_STUB_PORT=8125`<br>`SOUNDEO_STUB_UNPARSEABLE_QUERIES=["Broken Lookup Broken Artist"]` |
| cwd   | `.` |

## api

| | |
|---|---|
| start | `./gradlew --no-daemon migrate && ./gradlew --no-daemon bootRun` |
| ready | `curl -fsS http://127.0.0.1:8120/health/internal && docker compose -p label-follower-acceptance -f docker-compose.yml exec -T mysql mysql -uroot labelfollower < ../docs/assets/seed.sql` |
| port  | `8120` |
| stop  | `fuser -k 8120/tcp \|\| true` |
| build | `./gradlew --no-daemon classes` |
| env   | `MYSQL_HOST=localhost`<br>`MYSQL_PORT=8122`<br>`MYSQL_USER=root`<br>`MYSQL_PASSWORD=`<br>`KTOR_PORT=8120`<br>`TELEMETRY_CONSOLE=true`<br>`SPOTIFY_CLIENT_SECRET=dev-spotify-client-secret`<br>`SPOTIFY_AUTH_URI=http://127.0.0.1:8124/api/token`<br>`SPOTIFY_API_URI=http://127.0.0.1:8124`<br>`SOUNDEO_EMAIL=dev-soundeo@example.test`<br>`SOUNDEO_PASSWORD=dev-soundeo-password`<br>`SOUNDEO_BASE_URI=http://127.0.0.1:8125`<br>`CATALOG_WINDOW_ROLLING=P10Y` |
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
