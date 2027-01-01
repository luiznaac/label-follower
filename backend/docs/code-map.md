# Code map

Module → key files → seam index for the `backend/` lane, plus the app entry points. This is the family's oldest backend: a **single Gradle module** using Spring MVC (not the multi-module Ktor split of chameidor/portfolio-2), so each package cluster is a module. Ports live in `usecases/`, vendor adapters in `integrations/`, and `LayeringTest` (Konsist) enforces the separation. Vocabulary: **module**, **interface**, **seam**, **adapter**.

## Modules

### `api` — Spring MVC controllers
**Purpose**: the HTTP boundary — thin `@RestController`s that extract request data and delegate straight to a usecase.
**Files**: `backend/src/main/kotlin/com/rafaelfo/labelfollower/api/ConsolidatorController.kt`, `api/IntrospectController.kt`, `api/TrackController.kt`, `api/AuthController.kt`, `api/HealthController.kt`, `api/ProblemDetailsAdvice.kt`, `api/ErrorTaxonomy.kt`
**Seam(s)**:
- **Controller → usecase** (`ConsolidatorController.kt`, `IntrospectController.kt`, `TrackController.kt`) — calls `Consolidator.introspectAllLabelsAndNotify()`, or `TrackFinder.findBy(isrc)` followed by `LabelIntrospector.introspectFrom(...)` / `.discoverNewTracksFrom(...)`. Keep business logic out of the method body; only path-variable and header extraction belong here.
- **Auth boundary** (`AuthController.kt`) — `GET /auth/spotify/status`, `POST /auth/spotify/exchange` and `DELETE /auth/spotify`; the code exchange is server-side, so the backend owns the refresh token and the frontend never holds one.
- **Health surface** (`HealthController.kt`) — `GET /health` delegates to `HealthHandler` and maps each result to the snake_case component list; `GET /health/internal` is the cheap liveness body `{"is_healthy":true}`. The Docker health probe calls the latter.
- **Error boundary** (`ProblemDetailsAdvice.kt`, `ErrorTaxonomy.kt`) — `ProblemDetailsAdvice` renders every failure as RFC 9457 ProblemDetails with the bounded `code` extension; domain exceptions map to per-class status/title/stable detail, framework rejections keep their framework status with the status-driven code map, and unexpected exceptions stay 500. The advice sets the domain-code request attribute read by `RequestTelemetryFilter`.

### `usecases` — business logic and ports
**Purpose**: the orchestration services plus the port interfaces the integration layer implements, and the health-check domain model.
**Files**: `backend/src/main/kotlin/com/rafaelfo/labelfollower/usecases/{Consolidator,LabelIntrospector,TrackFinder,CatalogWindow}.kt`, `usecases/{OurInfoGateway,ExternalInfoGateway,UserInfoGateway,AuthGateway}.kt`, `usecases/error/DomainException.kt`, `usecases/health/{HealthChecker,HealthCheckResult,HealthHandler,HealthTelemetry}.kt`
**Seam(s)**:
- **`OurInfoGateway`** (`usecases/OurInfoGateway.kt`) — persisted label/track data (`getTracksFrom`, `saveTracks`, `getLabelBy`, `getLabels`); implemented by `OurInfoGatewayImpl`. It exposes only `Label`/`Track`, never Exposed types.
- **`ExternalInfoGateway`** (`usecases/ExternalInfoGateway.kt`) — third-party lookups (`findTrackBy` → `TrackLookup`, `getAlbumsFrom(label, interval)` → albums); implemented by `SpotifyGateway`. No `Spotify*` type may appear in `usecases/`.
- **`UserInfoGateway`** (`usecases/UserInfoGateway.kt`) — playlist creation (`createPlaylistWith`); implemented by `SpotifyUserPlaylistGateway`.
- **`AuthGateway`** (`usecases/AuthGateway.kt`) — the generic auth port behind `AuthController`: `isConnected`, `connect`, `disconnect`, `getFreshAccessToken`. It carries no account id and no Spotify type; the Spotify account/token and the playlist adapter's account lookup stay inside `integrations/spotify/`.
- **`CatalogWindow`** (`usecases/CatalogWindow.kt`) — the configured rolling window (`catalog.window.rolling`): ISO-8601 period/duration parsed once at boot (invalid/zero/negative fails boot), resolved per catalog read from the injected UTC `Clock` as `[now − rolling, now)`. Explore and Consolidate both resolve it through `LabelIntrospector`.
- **`HealthChecker`** (`usecases/health/HealthChecker.kt`) — the inbound port every health component implements (`getHealthStatus(): HealthCheckResult`); `HealthHandler` collects the whole `Set<HealthChecker>` Spring builds. A new component is one `@Component` in `integrations/`.
- **`HealthHandler`** (`usecases/health/HealthHandler.kt`) — the `GET /health` orchestration: run every checker, record each result through `HealthTelemetry`, return the list; the controller only maps it to its response DTO.
- **`HealthTelemetry`** (`usecases/health/HealthTelemetry.kt`) — records the last result per component into the `health.check.status` gauge, increments `health.check.failures` per failed check and logs only the WARN/INFO state transitions. The gauge callback reads the last observation and never performs I/O.
- **Track lookup** (`TrackFinder.kt`) — `findWithLabelBy(isrc)` maps the external gateway's single-track lookup to `ResourceNotFoundException` when null; `findBy(isrc)` unwraps its track, so an unknown well-formed ISRC is a usecase-level `404 resource_not_found`. The lookup carries the album/label evidence so introspect/discover do not repeat the ISRC search.
- **Orchestration order** (`Consolidator.kt`) — `getLabels()` → `discoverNewTracksFrom(...)` per label → `createPlaylistWith(...)` only for non-empty results; don't reverse it or notify before discovery finishes.
- **Domain errors** (`usecases/error/DomainException.kt`) — transport-agnostic bounded failure classes carrying their stable code; the API advice maps them to HTTP and boundary telemetry reads the code from the request attribute.

### `usecases/telemetry` — telemetry contract constants
**Purpose**: the token-free names every telemetry wiring and test shares — semconv attribute keys, the bounded `error.type` code map and the metric catalog (names, units, buckets, attribute allowlists).
**Files**: `backend/src/main/kotlin/com/rafaelfo/labelfollower/usecases/telemetry/{TelemetryAttributes,MetricCatalog,TelemetryLogging}.kt`
**Seam(s)**: **catalog ↔ wiring** — `TelemetryViews` and the contract tests read the same constants, so a series cannot drift between the SDK configuration and its assertion. The OTel **API** may be imported here; SDK, exporters and instrumentation may not.

### `models` — domain data
**Purpose**: plain Kotlin data classes with no framework annotations.
**Files**: `backend/src/main/kotlin/com/rafaelfo/labelfollower/models/Label.kt`, `models/Track.kt`, `models/TrackLookup.kt`, `models/Album.kt`, `models/ReleaseDate.kt`, `models/CatalogInterval.kt`, `models/Isrc.kt`
**Seam(s)**: **`Label.matches(...)`** (`models/Label.kt`) is the label-identity rule — name equality plus copyright overlap (case-insensitive) — shared by the Spotify adapter and persistence; changing it affects both sides. **`ReleaseDate.parse(...)` / `CatalogInterval.contains(...)`** (`models/ReleaseDate.kt`, `models/CatalogInterval.kt`) own the precision-aware half-open window rule: a release date normalizes to the end of its precision period (day → date 00:00 UTC, month → month end, year → Dec 31) before the `[since, until)` check, so day/month/year releases land in exactly one adjacent window. **`Isrc.parse(...)`** (`models/Isrc.kt`) normalizes (trim, optional leading `ISRC` label, spaces/hyphens, uppercase) and validates the compact 12-character structure, rejecting malformed input with `InvalidArgumentException`; controllers parse through it at the API boundary. `LayeringTest` keeps `models/` free of Spring, Exposed, OkHttp and Jackson.

### `integrations/database` — Exposed adapter
**Purpose**: implements `OurInfoGateway` against MySQL via Exposed.
**Files**: `backend/src/main/kotlin/com/rafaelfo/labelfollower/integrations/database/{OurInfoGatewayImpl,AllTables,LabelTable,LabelTrackTable,TrackTable,SpotifyAccountTable,SpotifyAccountStore,MySqlConnectionHealthCheck}.kt`
**Seam(s)**:
- **Adapter seam** (`OurInfoGatewayImpl.kt`) — `transaction { … }` stays inside this package; `LabelTable`/`LabelTrackTable`/`TrackTable` map the schema, `SpotifyAccountTable` stores the backend's Spotify login.
- **Single-account store seam** (`SpotifyAccountStore.kt`) — `SpotifyAccountStore`/`ExposedSpotifyAccountStore` read and write the single `spotify_account` row; `replace` deletes a different account row and upserts the connected one in one transaction, and `updateRefreshToken` persists a rotated refresh token before the adapter publishes it.
- **Health adapter seam** (`MySqlConnectionHealthCheck.kt`) — the `mysql-connection` component; it runs `SELECT 1` through the shared Exposed `Database` and degrades every failure to an unhealthy `HealthCheckResult`, so the endpoint answers even when MySQL is down. Time comes from the injected `Clock`.
- **Schema source of truth** (`AllTables.kt`) — `allTables` feeds `MigrationScripts` and `MigrationSchemaTest`; a new table must be registered here, and `V1__init.sql` must match.

### `integrations/spotify` — Spotify adapters
**Purpose**: implements `ExternalInfoGateway`, `UserInfoGateway` and `AuthGateway` against the real Spotify API.
**Files**: `backend/src/main/kotlin/com/rafaelfo/labelfollower/integrations/spotify/{SpotifyGateway,SpotifyAlbumGateway,SpotifyTrackGateway,SpotifyLabelGateway,SpotifyUserPlaylistGateway,SpotifyHttpClient,Sleeper,JitterSource,SpotifyAuth,SpotifyUserAuth,SingleFlightTokenCache,TokenEndpointRejectedException,SpotifyConfig}.kt`; `integrations/spotify/models/*`, `integrations/spotify/responses/*`
**Seam(s)**:
- **`SpotifyGateway` → `ExternalInfoGateway`** (`SpotifyGateway.kt`) — composes the album/track/label gateways; an empty Spotify search returns `null` from `findTrackBy` so the usecase owns the not-found outcome, and Spotify JSON models stay inside this package. The single-track lookup returns the track with its album/label evidence (one ISRC search plus one album fetch), and `getAlbumsFrom` applies the caller's explicit `CatalogInterval` to precision-normalized release dates instead of any hardcoded cutoff.
- **`SpotifyHttpClient` → `RafaHttp`** (`SpotifyHttpClient.kt`, `Sleeper.kt`, `JitterSource.kt`) — the adapter-local retry/status policy: safe GETs retry up to three total attempts with exponential full jitter on 5xx/transport errors; 429 honours a ≤5s `Retry-After` inside the same budget while `QUOTA_EXCEEDED` fails fast; writes are never retried; added wait is capped at 10s per call and all statuses map to the bounded domain error classes (`permission_denied`, `unauthenticated`, `upstream_error`; parse failures become `upstream_invalid_payload` in `ResponseHelpers`). Every Spotify gateway and auth flow calls this client, never `RafaHttp` directly.
- **`SpotifyUserPlaylistGateway` → `UserInfoGateway`** (`SpotifyUserPlaylistGateway.kt`) — resolves the connected account inside the integration layer, creates the playlist through `POST /v1/me/playlists`, adds tracks in 100-URI chunks through `POST /v1/playlists/{id}/items`, and names it from the injected UTC clock; chunk size and name format are adapter-local.
- **Caps and payload safety** (`SpotifyCaps.kt`, `SpotifySearchQuery.kt`, `PayloadValidation.kt`) — search caps (limit 1–10, `offset + limit ≤ 1000`), albums ≤ 20 ids and tracks ≤ 100 ids are enforced before the request is sent; nullable DTOs turn missing/blank domain-required fields into `upstream_invalid_payload`, keep absent optional fields lenient, and filter null slots from bulk responses.
- **`SpotifyAuth` / `SpotifyUserAuth` / `SingleFlightTokenCache`** (`SpotifyAuth.kt`, `SpotifyUserAuth.kt`, `SingleFlightTokenCache.kt`, `TokenEndpointRejectedException.kt`) — client-credentials vs user-token exchange, refresh and the one shared per-process single-flight cache (mutex + double-check, 60s expiry skew, refresh event logged only after success). The user-token path persists a rotated refresh token before publishing the access token, wipes the account row on a refresh `400 invalid_grant` with a `credentials_rejected` WARN and `401`, keeps the row on other 4xx and 5xx/transport, and self-heals one data-call 401 through a forced refresh and a single retry. Both mark token-endpoint calls `tokenRequest = true` so credential rejection maps to `unauthenticated`.
- **`SpotifyUserAuth` → `AuthGateway`** (`AuthController.kt`) — the controller depends only on the generic `usecases/AuthGateway`; the account row and token caches stay here and behind `SpotifyAccountStore`. `replace` atomically leaves one account row on connect and `disconnect` clears the cache.

### `config/telemetry` — OpenTelemetry wiring
**Purpose**: the composition-root seam for logs and metrics. It builds the OTel SDK from `TelemetrySettings`, installs the Logback appender, pins the metric views, redacts MDC, renders the prod JSON record, binds `request.id` and emits the single 4xx/5xx boundary record.
**Files**: `backend/src/main/kotlin/com/rafaelfo/labelfollower/config/telemetry/{Telemetry,TelemetrySettings,TelemetryExporters,TelemetryConfig,TelemetryResource,TelemetryViews,TelemetryJsonProviders,RedactingMdcFilter,RequestId,RequestTelemetryFilter,BoundaryTelemetry,ServletTelemetryConfig}.kt`; `backend/src/main/resources/logback-spring.xml`
**Seam(s)**:
- **SDK lifecycle** (`TelemetryConfig.kt`) — resolves `telemetry.*` from the Spring environment, builds the SDK once, installs the Logback appender and flushes in `@PreDestroy`. It also publishes the meter and the single `HealthTelemetry` bean. No `TracerProvider` and no trace exporter; a missing endpoint under `production` fails at boot.
- **Request correlation** (`RequestTelemetryFilter.kt`, `BoundaryTelemetry.kt`) — the filter runs at `HIGHEST_PRECEDENCE` (the framework instrumentation filter follows one rung behind), resolves/echoes `X-Request-ID`, binds `request.id` in MDC and owns the one boundary record; the resolver runs first in the exception chain and only stores the failure for the filter.
- **Redaction** (`RedactingMdcFilter.kt`) — one Logback `TurboFilter` ahead of both appenders, so the OTLP record and the stdout line cannot diverge.

### `integrations/httputils` — shared HTTP wrapper
**Purpose**: the single-attempt OkHttp transport, the shared Jackson mapper, and the response helpers every Spotify gateway uses.
**Files**: `backend/src/main/kotlin/com/rafaelfo/labelfollower/integrations/httputils/{RafaHttp,ResponseHelpers,OkHttpConfig,RequestIdInterceptor}.kt`
**Seam(s)**: **`RafaHttp`** is the single-attempt transport (no retry; JSON writes carry `Content-Type: application/json; charset=utf-8`); **`ResponseHelpers`** owns the one shared Jackson `JsonMapper` for inbound parsing and outbound JSON, checks `isSuccessful` before parsing and maps parse/missing-field failures to `upstream_invalid_payload`; changing either interface touches every Spotify gateway. It must never be imported from `usecases/` or `models/` (`LayeringTest`). **`OkHttpConfig`** owns the one shared `Call.Factory` with per-attempt timeouts (connect 10s / read 15s / write 15s / call 30s) and transport-level retry disabled, so the OkHttp instrumentation records `http.client.request.duration` and `RequestIdInterceptor` propagates `request.id` from MDC while `SpotifyHttpClient` owns the retry budget.

### `application` and `config` — boot and infrastructure
**Purpose**: the Spring Boot entry, the profile/config beans, and the Flyway migration tooling.
**Files**: `backend/src/main/kotlin/com/rafaelfo/labelfollower/application/Boot.kt`; `config/{Config,DatabaseConfig}.kt`; `config/migration/{MigrationScripts,Migrator,MysqlEnv}.kt`; `profiles/Development.kt`
**Seam(s)**:
- **Boot** (`application/Boot.kt`) — `@ComponentScan("com.rafaelfo.labelfollower")`; it must match `mainClass` in `build.gradle.kts`.
- **Clock and catalog window** (`config/Config.kt`) — the injected `Clock` bean is UTC, and the `CatalogWindow` bean parses `catalog.window.rolling` at boot so an invalid, zero or negative period/duration fails startup.
- **Migration seam** (`config/migration/MigrationScripts.kt` + `AllTables.kt`) — regenerates `V*.sql`; `Migrator.main()` is a standalone process run by `deploy/entrypoint.sh` before the app, and aborts the container on failure.
- **Connection seam** (`config/DatabaseConfig.kt`) — `mysqlJdbcUrl(...)` is shared with `Migrator`, keeping Exposed and Flyway on one URL.

### Build, tests and deploy
**Purpose**: the Gradle/detekt baseline, the layering guard, and the packaging story.
**Files**: `backend/build.gradle.kts`, `backend/settings.gradle.kts`, `backend/config/detekt/{config,format}.yml`; `backend/src/test/kotlin/com/rafaelfo/labelfollower/architecture/LayeringTest.kt`, `config/migration/MigrationSchemaTest.kt`, `integration/{KotestConfig,MySqlContainerExtension,IntegrationTest,IntegrationTestSupport,HarnessContractTest}.kt`, `integrations/database/OurInfoGatewayIntegrationTest.kt`, `usecases/{LabelIntrospectorTest,TrackFinderTest}.kt`, `usecases/health/HealthTelemetryTest.kt`, `api/HealthControllerTest.kt`, `integrations/spotify/*Test.kt`, `models/LabelTest.kt`, `integrations/httputils/RafaHttpTest.kt`; `backend/src/test/resources/{application-test.properties,mysql-test-conf/my.cnf}`; `deploy/{entrypoint.sh,nginx.conf.template,supervisord.conf}`, `docker-compose.yml`, `Dockerfile`
**Seam(s)**:
- **Test lanes** (`build.gradle.kts`) — `unitTest` excludes `integration`-tagged specs and never loads the harness; `integrationTest` runs only those specs after `dockerPreflight` with the Docker API version probe; `test` is the full lane, depending on `integrationTest` and then running the same unit-spec half without loading the harness into that JVM.
- **Integration harness** (`integration/MySqlContainerExtension.kt`, `KotestConfig.kt`, `IntegrationTest.kt`) — one shared Testcontainers MySQL per test JVM, migrated once, publishing `mysql.*` coordinates and an OS-probed `server.port` as system properties; `@IntegrationTest` boots the real Spring context on that free port and `getBean<T>()` resolves beans. `HarnessContractTest` pins the contract.
- **Persistence integration spec** (`integrations/database/OurInfoGatewayIntegrationTest.kt`, `SpotifyAccountStoreIntegrationTest.kt`) — runs `OurInfoGateway` round-trip and idempotency and the single-account replace/update/delete transaction over the shared MySQL.
- **Layering guard** (`architecture/LayeringTest.kt`) — Konsist fails the build if `usecases/` imports `integrations/` or Spotify types, `AuthController` imports Spotify adapters/integrations, or `models/` imports framework/vendor packages; this is the compensation for not having one Gradle module per layer.
- **Schema guard** (`config/migration/MigrationSchemaTest.kt`) — asserts Exposed's `allTables` needs no extra migration against the harness's already-migrated database.
- **Deploy entry** (`deploy/entrypoint.sh`) — migrate, then start the app; `nginx.conf.template` serves the built SPA and proxies `/api`. The image `HEALTHCHECK` probes nginx and `GET /health/internal` on the API port, so either process failing marks the container unhealthy.

## Entry points

- `backend/src/main/kotlin/com/rafaelfo/labelfollower/application/Boot.kt` — Spring Boot `main()`; component-scans the whole package.
- `backend/src/main/kotlin/com/rafaelfo/labelfollower/config/migration/Migrator.kt` — standalone `main()`; Flyway `migrate()`, run by `deploy/entrypoint.sh`.
- `backend/src/main/kotlin/com/rafaelfo/labelfollower/config/migration/MigrationScripts.kt` — standalone `main()`; the Exposed migration-script generator (`-Pname=…`).
- `backend/src/main/kotlin/com/rafaelfo/labelfollower/integrations/database/AllTables.kt` — `allTables`, consumed by both the generator and `MigrationSchemaTest`.
- `backend/src/main/resources/db/migration/V1__init.sql` — the applied schema; must match `AllTables`.
- `backend/src/test/kotlin/com/rafaelfo/labelfollower/integration/KotestConfig.kt` — Kotest project config registering the Spring extension and shared MySQL container extension for the integration lane.
