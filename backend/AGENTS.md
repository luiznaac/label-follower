# AGENTS.md — label-follower (backend)

Development guidelines for anyone (human, agent, or tool) working in `backend/` (the Kotlin/Spring service). The repo is a two-project monorepo — see the root [AGENTS.md](../AGENTS.md) for the layout and the one cross-cutting rule, and [frontend/AGENTS.md](../frontend/AGENTS.md) for the SPA. Backend tasks run through the Gradle wrapper in this directory.

## Code map

- [`docs/code-map.md`](docs/code-map.md)

## What this service does

label-follower discovers new tracks from record labels the user follows on Spotify and builds a playlist out of them. Given a track (an ISRC or a Spotify track link), it resolves which label released it and follows that label's signature; consolidation then diffs the label's releases against the tracks already delivered to find genuinely new releases — and builds a Spotify playlist with them.

## Architecture

**This is the oldest project in the `luiznaac` personal family and predates the `application/gateway/http-api/usecase/persistence` multi-module split used by [chameidor](https://github.com/luiznaac/chameidor/blob/master/AGENTS.md) and [portfolio-2](https://github.com/luiznaac/portfolio-2/blob/master/AGENTS.md). The repo was given a `backend/` + `frontend/` split to add a web UI (mirroring [shougong](https://github.com/luiznaac/shougong/blob/master/AGENTS.md)), but `backend/` itself is still a single Gradle module using plain Spring MVC, not Ktor. Do not restructure it into the multi-module Ktor shape unless explicitly asked — that flat single-module layout is an intentional (if dated) characteristic, not a bug to fix.**

Single Gradle module, `backend/src/main/kotlin/com/rafaelfo/labelfollower/`:

- **`api/`** — `@RestController`s (Spring MVC, not Ktor). Thin: each endpoint delegates directly to a usecase class. `ConsolidatorController`, `LabelFollowerController`, `LabelCandidatesController`, `SoundeoController`, `AuthController`, `HealthController`; `ProblemDetailsAdvice` + `ErrorTaxonomy` own the RFC 9457 error boundary.
- **`usecases/`** — business logic as `@Service`/plain classes (`Consolidator`, `LabelIntrospector`, `LabelDiscoverer`, `LabelCandidateReviewer`, `LabelFollower`, `CatalogWindow`, `TrackRecorder`), the consolidation outcome contract (`ConsolidateOutcome`), plus **port interfaces** implemented by the integrations layer: `OurInfoGateway` (persisted label/track reads and label candidates), `TrackRecordingGateway` + `UnitOfWork` (the single label/track write path behind `TrackRecorder` and its cross-call transaction scope), `ExternalInfoGateway` (Spotify `label:` search, artist-roster albums and single-track lookups), `UserInfoGateway` (playlist create/add/read on the user's Spotify account), `AuthGateway` (connected status, connect/disconnect and fresh access token, carrying no account id), `PlaylistRunGateway` (the playlist-progress run store), `HealthChecker` (one health component). `usecases/health/HealthHandler` aggregates the checkers, and `usecases/health/HealthTelemetry` owns the `health.check.*` instruments and transition records. `usecases/error/DomainException` holds the bounded failure classes the transport maps to ProblemDetails.
- **`integrations/`** — implementations of the usecase ports:
  - `integrations/database/` implements `OurInfoGateway` (batch-loaded label collections plus candidate evidence persistence), `TrackRecordingGateway` (`TrackRecordingGatewayImpl`, the label/track write path: label signature, tracks, albums, `album_track` and `label_track` links) and `UnitOfWork` (`ExposedUnitOfWork`, Exposed `transaction {}` whose nested calls join the outer transaction) against MySQL via Exposed (`*Table`/`*Entity` classes — see `config/DatabaseConfig.kt` for the connection and the "Database migrations" section for how the schema itself is managed) and `HealthChecker` for the `mysql-connection` component (`MySqlConnectionHealthCheck`). `SpotifyAccountStore`/`ExposedSpotifyAccountStore` own the single-row `spotify_account` persistence used by the Spotify auth adapter.
  - `integrations/spotify/` implements `ExternalInfoGateway`/`UserInfoGateway`/`AuthGateway` against the real Spotify API (`SpotifyAlbumGateway`, `SpotifyTrackGateway`, `SpotifyLabelGateway`, `SpotifyArtistGateway`, `SpotifyUserPlaylistGateway`, `SpotifyHttpClient` — the adapter-local retry/status policy, `SpotifyAuth`, `SpotifyUserAuth`, `SingleFlightTokenCache` — the shared single-flight token cache, plus `models/`/`responses/` for the Spotify JSON shapes). `SpotifyUserPlaylistGateway` resolves the connected account and fresh token inside the integration layer.
  - `integrations/soundeo/` implements `TrackSearchGateway` against Soundeo's authenticated web session (`SoundeoGateway`, `SoundeoConfig`, `SoundeoPacer`, `SoundeoLoginForm`, `SoundeoSearchParser`): login form + `snd` cookie reuse/re-login, paced `GET /search` page-1 parsing of `.trackitem` rows, and run-level `SoundeoUnavailableException` (`soundeo_unavailable`) on missing/rejected credentials.
  - `integrations/httputils/` — the single-attempt OkHttp transport (`RafaHttp`), the shared Jackson mapper/response helpers (`ResponseHelpers`) and the shared client configuration (`OkHttpConfig`).
- **`models/`** — plain domain data classes `Label`, `LabelCandidate`, `Track`, `PlaylistRun` and `NewReleases`, the label-identity rules (`LabelCanonicalization`, `LabelMembership`, `AcceptedRelease`), plus the value types `Isrc` (normalizes and validates ISRC input), `TrackInput` (ISRC or Spotify track link/URI parser), `Album`, `ReleaseDate`, `CatalogInterval` and `TrackLookup`.
- **`application/`** — `Boot.kt`, the Spring Boot entry point.
- **`config/`, `profiles/`** — Spring `@Configuration`/`@Profile` setup (`Development.kt`).

Dependency direction is the same "interface in the consuming layer, implementation in the integration layer" idea as the other repos in this family — just without a separate Gradle module per layer. `OurInfoGateway`/`ExternalInfoGateway`/`UserInfoGateway`/`AuthGateway`/`PlaylistRunGateway` live in `usecases/`; `OurInfoGatewayImpl`, `PlaylistRunGatewayImpl` and the Spotify gateways live in `integrations/`.

## Design principles

- **Controllers stay thin.** They extract request data (path variables, the `Authorization` header) and call straight into a usecase method — see `ConsolidatorController`, `LabelFollowerController`. Put logic in `usecases/`, not in the controller.
- **Gateways are named for what they abstract, not for the vendor**, from the usecase's point of view: `OurInfoGateway` (our own stored data), `ExternalInfoGateway`/`UserInfoGateway` (third-party data). The Spotify-specific naming only appears once you're inside `integrations/spotify/`. Keep new integrations following this "generic port, vendor-specific implementation" split — don't have a usecase depend on a `Spotify*` type directly.
- **Bearer tokens are handled at the controller boundary.** `ConsolidatorController` strips the `Bearer ` prefix before passing the token down — follow this pattern for any new endpoint that needs the user's Spotify token, rather than parsing it deeper in the call stack.
- **One recording write path.** `TrackRecorder` owns all write-path persistence for a label's discovered releases (albums plus any standalone run-track snapshot); `OurInfoGateway` label/track reads are pure reads (never create a label, copyright or track), while label-candidate evidence persistence (record/decide) lives on `OurInfoGateway` for discovery. Cross-call transaction scope (recording + run completion) goes through `UnitOfWork.inTransaction {}`; gateway methods keep their own self-contained `transaction {}`, and nested Exposed calls join the outer transaction.
- **Errors are bounded domain codes, never free text.** Throw one of `usecases/error/DomainException`'s subclasses; `ProblemDetailsAdvice` renders every failure as an RFC 9457 ProblemDetail (`type: about:blank`, per-class `title`/stable `detail`, `instance` = request path, `code` extension) and exposes the domain code to boundary telemetry so `error.type` equals it (4xx WARN, 5xx domain ERROR stacktrace-free). Framework rejections keep their framework status with the status-driven code map; unexpected exceptions stay 500 with the class-name `error.type`. See `docs/observability.md` §3.

## How to implement a new feature (walkthrough)

Example: adding a new way to discover tracks.

1. Add any new domain type to `models/` if needed (keep it a plain data class, like `Label`/`Track`).
2. If the feature needs new external data, add a method to an existing port interface in `usecases/` (or a new one, if it's a genuinely different concern), and implement it in the matching `integrations/` package.
3. Add the orchestration logic as a method on an existing usecase class (`Consolidator`, `LabelIntrospector`, `LabelFollower`) or a new `@Service` class in `usecases/` if it doesn't fit an existing one.
4. Expose it via a thin `@RestController` method in `api/`, following the existing controllers' style (constructor-injected usecase, minimal logic in the method body).
5. Add unit tests for the usecase logic (see "Testing") — don't skip this even though the project is small; it's the primary safety net here since there's no separate integration-test module.

## Code style

Detekt + `detekt-formatting`, split `config/detekt/config.yml` + `format.yml` — but this is an **older iteration** of the shared template: `ForbiddenComment` still uses `values: ['FIXME:', 'STOPSHIP:', 'TODO:']` rather than the newer `comments: [{value: ...}]` structure used in `environments/kotlin`. **Do not "fix" this to match the other repos unless asked** — it's a known, harmless divergence, not a defect.

Run `./gradlew detekt` before finishing a change.

## Coding standards

- [`CODING_STANDARDS.md`](CODING_STANDARDS.md) — "the language-idiom rules the tooling does not enforce"

## Observability

- [`docs/observability.md`](docs/observability.md) — the normative logging & metrics contract (OpenTelemetry logs + metrics over OTLP, no traces); read it before adding or changing anything that emits telemetry
- The wiring lives in [`config/telemetry/`](src/main/kotlin/com/rafaelfo/labelfollower/config/telemetry): SDK build and `@PreDestroy` flush, resource, metric views, redaction, structured events, the servlet correlation filter and its boundary resolver.
- `usecases/telemetry/` holds the token-free contract constants (`MetricCatalog`, `TelemetryAttributes`) shared by wiring and tests — the OTel **API** is allowed there, the SDK and instrumentation are not.
- `usecases/telemetry/TelemetryLogging.kt` is the structured `event()` call — SLF4J is allowed there, the SDK is not.
- `integrations/httputils/OkHttpConfig.kt` is the one shared outbound client: OkHttp instrumentation, per-attempt timeouts, transport-level retry disabled and `X-Request-ID` propagation.

## Testing

Kotest (`kotest-runner-junit5`, `kotest-extensions-spring`), MockK. Test source roots:

- `src/test/kotlin/com/rafaelfo/labelfollower/...` — every spec, **mirroring the main package layout**: a spec for `foo/Bar.kt` lives at `src/test/kotlin/foo/BarTest.kt`, in the same package.
- `src/test/resources/` — fixtures read from the test classpath (e.g. `mysql-test-conf/my.cnf` for the Testcontainers MySQL).

Search for an existing spec and an existing fixture **before creating a new one** — a near-duplicate spec is the usual miss.

Two lanes:

```bash
./gradlew unitTest --no-daemon        # Docker-free lane — the pre-commit hook runs this
./gradlew integrationTest --no-daemon # Docker-backed integration lane
./gradlew test --no-daemon            # every spec, Docker-backed ones included (the CI lane)
```

`unitTest` is a `Test` task over the same source set with the `integration` tag excluded. That tag is the convention for any spec that needs a Docker daemon: `MigrationSchemaTest`, `HarnessContractTest` and `OurInfoGatewayIntegrationTest` carry it as Kotest's `@Tags("integration")`. Kotest filters on its own annotation and ignores both the JUnit `@Tag` and the JUnit platform `excludeTags` filter, so the exclusion rides on Kotest's tag expression (`kotest.tags=!integration`), not on a second marker. `integrationTest` runs only the integration-tagged specs (via `kotest.tags=integration`) after `dockerPreflight` (which probes `docker info` with a 30s limit and fails in seconds — CLI missing, non-zero exit (a permission-denied socket included) or no return within 30s — with a message naming the Docker-free lane, instead of leaving an opaque `DockerClientProviderStrategy` error in the HTML report). `test` is the full Docker-backed lane: it runs `integrationTest` and then the same Docker-free unit specs, so CI keeps `./gradlew detekt test`.

The integration lane follows the portfolio-2 harness (`src/test/kotlin/.../integration/`): `KotestConfig` registers `SpringExtension`, `MySqlContainerExtension` and `SpotifyStubExtension`. The MySQL extension starts one `MySQLContainer` per test JVM, migrates it to head once, publishes its coordinates as `mysql.*` system properties (plus an OS-probed free `server.port`) before any Spring context resolves them, truncates tables between `@IntegrationTest` specs, and stops the container after the project. `@IntegrationTest` is the Spring test annotation (`@SpringBootTest` on a defined port, `test` profile, isolated per test); `getBean<T>()` resolves beans from that context. `SpotifyStubExtension` starts one `MockWebServer` per integration JVM and publishes `spotify.authUri`/`spotify.apiUri` system properties before any context boots, so the real Spotify adapters run against its fixture catalog and one-shot faults (`SpotifyStub.kt`). `HarnessContractTest` pins the published coordinates, free port and booted Spring context; `OurInfoGatewayIntegrationTest` is the sample persistence spec over real MySQL; `ConsolidationIntegrationTest` is the full-stack consolidation spec over real HTTP, MySQL and the Spotify stub. Only the `integrationTest` JVM sets `kotest.framework.config.fqn` to `KotestConfig` (Kotest 6 no longer scans for it), so the harness never intercepts the unit specs in `unitTest` or in `test`'s unit half.

Persistence specs live under `src/test/kotlin/.../integrations/database/`: `OurInfoGatewayIntegrationTest` covers pure reads, recording and batch-load query counts; `UnitOfWorkIntegrationTest` proves nested calls join the outer transaction (recording + run completion roll back together); `PlaylistRunGatewayIntegrationTest` covers the run store; `SpotifyAccountStoreIntegrationTest` the single account row. The full-stack `integration/ConsolidationIntegrationTest.kt` covers the end-to-end consolidation failure paths: the 401 precheck with no Spotify call, per-label playlist failures and `502 partial_failure` outcomes, the two-concurrent-requests `409 conflict`, playlist-missing fresh-run recovery, and recording-failure retry over an open run. Unit specs `usecases/TrackRecorderTest.kt`, `usecases/LabelIntrospectorTest.kt` and `usecases/ConsolidatorTest.kt` cover the recording write path, pure discovery and consolidation orchestration; `api/ConsolidatorControllerTest.kt` covers the consolidation HTTP outcome contract.

The integration lane also pins Testcontainers' `api.version` system property to the daemon's advertised Docker API version (`docker version --format '{{.Server.APIVersion}}'`). Testcontainers' shaded docker-java otherwise speaks an old Docker API version, which Docker 29+ rejects outright — that probe keeps the suite portable instead of hardcoding a version that goes stale.

Existing tests to use as a style reference: `SpotifyAuthTest.kt`, `LabelIntrospectorTest.kt`, `LabelFollowerTest.kt`; the telemetry contract suites live under `config/telemetry/`, `integrations/httputils/` and `usecases/health/`, with `api/HealthControllerTest.kt` covering the HTTP surface.

## Database migrations

The schema is versioned SQL under `src/main/resources/db/migration/V*.sql` — there is no more `mysql/init.sql`. Two tools, each doing one half of the job:

- **Exposed's migration module** (`config/migration/MigrationScripts.kt`) *generates* the SQL by diffing `integrations/database/AllTables.kt` (every `Table` object) against a live database. It never applies anything.
- **Flyway** (`config/migration/Migrator.kt`) *applies* those `V*.sql` files. It runs as a standalone `main()`, invoked from `deploy/entrypoint.sh` before the app starts — not from the Spring context — so a failed migration aborts the container instead of serving traffic against a stale schema. `baselineOnMigrate` means a database that already has the tables (e.g. a local volume from before migrations existed) gets stamped at V1 rather than re-running it.

Changing a table:

1. Edit the `Table` object in `integrations/database/` (and add it to `AllTables.kt` if it's new).
2. Point `MYSQL_HOST`/`MYSQL_USER`/`MYSQL_PASSWORD` at a database already migrated to head, then `./gradlew generateMigrationScript -Pname=V2__add_something` (or `npm run db:generate -- -Pname=V2__add_something` from the repo root). Review the generated `.sql` before committing — the diff is mechanical and won't know a rename is a rename rather than a drop-and-add.
3. `./gradlew migrate` (or `npm run db:migrate`) to apply it locally.

`config/migration/MigrationSchemaTest.kt` is the guard: it runs against the integration harness's shared Testcontainers MySQL, already migrated to head by `MySqlContainerExtension`, and asserts `MigrationUtils.statementsRequiredForDatabaseMigration(*allTables)` is empty. If a `Table` changes without a matching migration (or vice versa), this test fails. It carries the `integration` tag (see "Testing"), so the Docker-backed lanes run it and `unitTest` needs no Docker.

## Configuration

`src/main/resources/application.properties` (plus a `-production` variant):

| Key | Notes |
|---|---|
| `server.port` | `${KTOR_PORT:8120}` — 8120 is label-follower's `api` host port (see the root README's port table); the container overrides it with `--server.port=${API_PORT}`/8080 |
| `spotify.clientId` | Spotify app client ID (not secret, safe to commit) |
| `spotify.clientSecret` | `${SPOTIFY_CLIENT_SECRET}` — must be set as an env var, never hardcode a real value |
| `spotify.authUri` / `spotify.apiUri` | Spotify OAuth token endpoint and API base URL; env-overridable (`SPOTIFY_AUTH_URI` / `SPOTIFY_API_URI`) so the acceptance run can point both at the in-repo stub ([`scripts/spotify-stub.mjs`](../scripts/spotify-stub.mjs)). `apiUri` must stay a bare origin (no path), as `RafaHttp.buildRequestUrl` requires |
| `mysql.host` / `mysql.port` / `mysql.user` / `mysql.password` | host/user/password are required in production; the dev file defaults to `localhost`/`8122`/`root`/empty, matching `backend/docker-compose.yml up -d mysql` — 8122 is the block's `mysql` host port. The `-production` profile defaults the port to the fixed internal `3306` instead. **Connection posture (accepted):** Exposed URL-connect per transaction — no HikariCP/DataSource and no pool telemetry; revisit only if concurrency becomes material, confined to `config/DatabaseConfig.kt` |
| `catalog.window.rolling` | `${CATALOG_WINDOW_ROLLING:P3M}` — the rolling recent-catalog window as an ISO-8601 period (calendar years/months, e.g. `P3M`) or duration (days/time, e.g. `P30D`, `PT12H`); must be positive, and an invalid value fails boot. Resolved per catalog read from the injected UTC clock as `[now − rolling, now)`; release dates compare at the end of their precision period |
| Soundeo credentials | `SOUNDEO_EMAIL` / `SOUNDEO_PASSWORD` read from the environment with no defaults; `SOUNDEO_BASE_URI` defaults to `https://soundeo.com`. Missing/rejected credentials fail a run-level `soundeo_unavailable`. |
| `telemetry.service-name` | `${OTEL_SERVICE_NAME:label-follower}` — also the custom meter scope name |
| `telemetry.endpoint` | `${OTEL_EXPORTER_OTLP_ENDPOINT:}` — dev falls back to `http://localhost:4318`; **required under `production`** (boot fails without it) |
| `telemetry.console` | `${TELEMETRY_CONSOLE:false}` — dev-only console exporters; rejected under `production` |
| log level | `${LOG_LEVEL:-${LOGBACK_LOG_LEVEL:-INFO}}` — `LOGBACK_LOG_LEVEL` stays a deprecated alias |

The rest of the telemetry contract (`OTEL_*`, `SERVICE_VERSION`, `HOSTNAME`) is read from the environment untouched — see [`docs/observability.md`](docs/observability.md) §2. The production deploy must set `OTEL_EXPORTER_OTLP_ENDPOINT` and `OTEL_SERVICE_NAME` before the first ported image ships, and `deploy/supervisord.conf` sets `stopwaitsecs=20` to cover the SDK's 10 s shutdown flush.

The four host ports the project owns (api `8120`, web `8121`, mysql `8122`, frontend-dev `8123`) are recorded in [`.salgadinhos/ports.json`](../.salgadinhos/ports.json); `MysqlEnv.fromEnvironment()` in the migration path reads `MYSQL_PORT` with the same `8122` fallback.

## Build & maintenance

```bash
./gradlew build
./gradlew unitTest --no-daemon        # Docker-free lane
./gradlew integrationTest --no-daemon # integration lane, needs Docker
./gradlew test --no-daemon            # full suite, needs Docker
./gradlew dependencyUpdates           # CSV report in build/dependencyUpdates/report — check before bumping deps by hand
```

## Git

Remote: `git@github.com:luiznaac/label-follower.git`. Commits are lowercase, imperative/gerund (`"Persisting tracks to txt"`, `"Fixing tests"`), merged via numbered PRs.

## Related repositories

Same author/family as [chameidor](https://github.com/luiznaac/chameidor/blob/master/AGENTS.md) and [portfolio-2](https://github.com/luiznaac/portfolio-2/blob/master/AGENTS.md). The `backend/` + `frontend/` monorepo shape and the frontend stack are borrowed from [shougong](https://github.com/luiznaac/shougong/blob/master/AGENTS.md). See the Architecture note above for why this lane is the odd one out.
