# Code map

Module → key files → seam index for the `frontend/` lane, plus the app entry points. React 19 + Vite + TypeScript, Tailwind v4-in-CSS, TanStack Query v5 and React Router; `api/` → `components/` → `pages/` → `lib/`. Vocabulary: **module**, **interface**, **seam**, **adapter**.

## Modules

### `src/api` — backend adapter and wire types

**Purpose**: the only place that talks HTTP — the fetch wrapper, the hand-mirrored backend DTOs and the TanStack Query hooks.
**Files**: `frontend/src/api/client.ts`, `frontend/src/api/types.ts`, `frontend/src/api/queries.ts`
**Seam(s)**:

- **DTO mirror** (`api/types.ts`) — mirrors the serialized backend DTOs: `backend/.../models/Track.kt`, `models/LabelCandidate.kt` and the JSON returned by `backend/.../api/*Controller.kt` (camelCase, no `@JsonProperty`, except the snake_case `/health` contract); one alias per endpoint (`TrackLookupResponse`, `LabelCatalogResponse`, `DiscoverNewTracksResponse`, `ConsolidateResponse`, `SpotifyStatusResponse`, `ExchangeCodeRequest`, `LabelCandidate`/`LabelCandidatesResponse`, `ConfirmCandidateRequest`, `SoundeoConfigRequest`/`SoundeoConfigResponse`/`SoundeoPlaylistRef`/`SoundeoPlaylistLookupResponse`, `HealthResponse`/`HealthInternalResponse`) plus the consolidated per-label outcome mirror (`ConsolidateOutcome`, `ConsolidateStage`, `ConsolidateOutcomeError`) and the RFC 9457 `ProblemDetail` error mirror (`code`, optional `outcomes`). A backend DTO change edits this file in the same commit.
- **Fetch adapter** (`api/client.ts`) — `BASE` is `VITE_API_BASE ?? "/api"`; `ApiError` carries `status`, the bounded `code`, the optional consolidation `outcomes` and the message parsed from the ProblemDetail (`detail ?? title ?? statusText` via `lib/problem.ts`); `request<T>` guards `204` and empty bodies; `getCandidates` defaults to `status=pending`, `confirmCandidate`/`rejectCandidate` issue the per-candidate 204 requests, and `getSoundeoConfig`/`lookupSoundeoPlaylist`/`saveSoundeoConfig` drive the Soundeo configuration surface.
- **Query seam** (`api/queries.ts`) — the `keys` factory (`track`, `labelCatalog`, `spotifyStatus`, `candidates`, `soundeoConfig`, `soundeoPlaylist`) is the cache contract; `useTrack`/`useLabelCatalog` normalize and gate the ISRC before firing, `useDiscoverNewTracks` invalidates the label catalogue, the Spotify status/exchange/disconnect mutations invalidate `keys.spotifyStatus`, `useConfirmCandidate`/`useRejectCandidate` invalidate the candidate cache prefix after each per-candidate request (the confirm mutation forwards the optional `addAlias`/`addOwners` flags); `useSoundeoConfig` reads the config, `useLookupSoundeoPlaylist` gates the live per-field lookup on a parsed id, and `useSaveSoundeoConfig` seeds and invalidates the config cache.

### `src/pages` — routed screens

**Purpose**: the six screens — dashboard, label explorer, consolidation, candidate confirmation, Soundeo triage and the OAuth callback.
**Files**: `frontend/src/pages/Dashboard.tsx`, `pages/Explorer.tsx`, `pages/Consolidate.tsx`, `pages/LabelCandidates.tsx`, `pages/Soundeo.tsx`, `pages/SpotifyCallback.tsx`
**Seam(s)**:

- **Explorer** (`pages/Explorer.tsx`) — the ISRC in the URL search params drives three queries (track, catalogue, new-track discovery); the discover mutation is reset when the ISRC changes.
- **Consolidate** (`pages/Consolidate.tsx`) — the Spotify connection gate (`useSpotifyStatus()` chooses connect vs the consolidate/disconnect controls) plus the result surface: the pending hint, the 200 success summary with the per-label `OutcomeList` and empty copy, the 502 `partial_failure` message with the same list, and the 401 connect flow / 409 conflict message; consumes `lib/consolidate.ts` helpers and is pinned by jsdom render tests (`Consolidate.test.tsx`).
- **Candidate confirmation** (`pages/LabelCandidates.tsx`) — the `/candidates` dense table (prototype Variant B): `useCandidates()` supplies the pending rows; per-row and bulk confirm/reject issue one request per selected candidate and refresh the pending table; the two confirm-option checkboxes (`Adicionar apelido`, `Adicionar donos ℗`, both checked by default) choose the `addAlias`/`addOwners` flags sent with every confirm; evidence labels and Spotify album/track links come from the candidate row; its render tests run in jsdom (`LabelCandidates.test.tsx`).
- **Soundeo triage** (`pages/Soundeo.tsx`) — `/soundeo` (`Triagem Soundeo`, pt-BR): gates on the Spotify status (connect prompt, one-time reconnect prompt when `hasPlaylistReadScopes` is false), renders the configured-playlists summary row (live names/counts, ID with an attention marker when a stored lookup failed), blocks the run action with an explanation when unconfigured, and opens the variant-B config modal whose three fields parse a playlist id/URL, resolve live per field (`Verificando no Spotify…` → `✓ name · N faixas`), flag invalid/missing/duplicate ids inline, disable Save until all three resolve distinctly, and discard on cancel; pinned by jsdom tests (`Soundeo.test.tsx`).
- **OAuth callback** (`pages/SpotifyCallback.tsx`) — exchanges the `code` once (`useRef` guard against React StrictMode's double effect) and navigates to `/consolidate`; the backend stores the token.

### `src/components` — chrome and consolidation widgets

**Purpose**: the layout chrome plus the ISRC input, track list, status tiles and Spotify connect button.
**Files**: `frontend/src/components/{Layout,IsrcInput,TrackList,StatTile,SpotifyConnectButton}.tsx`
**Seam(s)**:

- **Chrome seam** (`components/Layout.tsx`) — the header nav (`/`, `/introspect`, `/consolidate`, `/candidates`, `/soundeo`) and the routed `<Outlet />`.
- **ISRC gate** (`components/IsrcInput.tsx`) — normalizes and validates through `lib/isrc.ts`, disables submit while invalid and handles Enter explicitly; every ISRC entry point goes through it.
- **Track rendering** (`components/TrackList.tsx`) — one row per `Track`, keyed by ISRC/Spotify id; `StatTile` is the dashboard tile primitive.

### `src/lib` — pure helpers and the Spotify redirect

**Purpose**: the unit-tested ISRC/candidate helpers, ProblemDetail and consolidation outcome mapping, plus the client-side start of the Spotify authorization flow.
**Files**: `frontend/src/lib/isrc.ts`, `lib/isrc.test.ts`, `lib/problem.ts`, `lib/problem.test.ts`, `lib/consolidate.ts`, `lib/consolidate.test.ts`, `lib/candidates.ts`, `lib/candidates.test.ts`, `lib/soundeo.ts`, `lib/soundeo.test.ts`, `lib/spotifyAuth.ts`
**Seam(s)**:

- **ISRC rule** (`lib/isrc.ts`) — `ISRC_RE` (`^[A-Z]{2}[A-Z0-9]{3}[0-9]{7}$`), `normalizeIsrc` (trim, strip an optional leading `ISRC` label, strip spaces/hyphens, uppercase) and `isValidIsrc`; the single validation used by both the input and the query hooks, pinned by `isrc.test.ts` and kept aligned with the backend `Isrc` value type.
- **ProblemDetail parser** (`lib/problem.ts`) — `parseProblem` extracts the bounded `code`, the `detail ?? title ?? statusText` message and the optional consolidation `outcomes` array from a ProblemDetail body; pinned by `problem.test.ts` and consumed by the fetch adapter.
- **Consolidation outcome mapping** (`lib/consolidate.ts`) — pure per-label row mapping (new-track summary, Spotify playlist URL, pt-BR stage label, error detail) and bounded error-code → screen state mapping; pinned by `consolidate.test.ts`.
- **Candidate state rules** (`lib/candidates.ts`) — `transitionCandidate` (pending → accepted/rejected; a decided candidate never transitions again, so rejected-stays-rejected), `pendingCandidates` and the pt-BR evidence label/tone map; pinned by `candidates.test.ts`.
- **Soundeo playlist parsing** (`lib/soundeo.ts`) — `extractPlaylistId` parses a raw 22-char playlist id, an `open.spotify.com/playlist/...` URL or a `spotify:playlist:` URI, `duplicateRoles` finds ids shared across the three config fields, and `ROLE_LABEL`/`SOUNDEO_ROLES` hold the pt-BR field labels; pinned by `soundeo.test.ts`.
- **Spotify redirect** (`lib/spotifyAuth.ts`) — `SPOTIFY_REDIRECT_URI` (exact-match loopback) and `beginSpotifyLogin()` build the consent URL requesting the modify plus playlist read scopes; the returned code is exchanged **server-side** through `useExchangeSpotifyCode`. No token is stored in the browser.

### Theme and root wiring

**Purpose**: the design tokens and the Vite/TypeScript/Biome build.
**Files**: `frontend/src/index.css`, `frontend/vite.config.ts`, `frontend/vite.config.test.ts`, `frontend/index.html`, `frontend/package.json`, `frontend/tsconfig*.json`, `frontend/biome.json`, `frontend/vitest.config.ts`
**Seam(s)**:

- **Theme seam** (`src/index.css`) — the `@theme` block owns the Spotify-green `brand-*` ramp and the `surface-*` background scale; the components consume those tokens by name.
- **Base-path seam** (`vite.config.ts`) — `base` is `/label-follower/` in production and `/` in dev; `main.tsx` derives the router `basename` from `import.meta.env.BASE_URL`.
- **Loopback seam** (`vite.config.ts`) — binds `127.0.0.1` (not `localhost`) on `FRONTEND_DEV_PORT ?? 8123` with `strictPort`, because Spotify's redirect-URI matching is exact; the config reads the env files through Vite's `loadEnv` and the `/api` proxy targets `VITE_API_TARGET ?? http://localhost:8120`.
- **Quality gate** (`package.json`) — `npm run check` = `typecheck` + Biome + Vitest; `npm test` runs Vitest, with `src/**/*.test.tsx` render tests opting into jsdom per file (`// @vitest-environment jsdom`).

## Entry points

- `frontend/src/main.tsx` — mounts React `StrictMode` with the `QueryClient` and the browser router.
- `frontend/src/App.tsx` — the route table: `/` under `Layout` (index `Dashboard`, `introspect`, `consolidate`, `candidates`, `soundeo`) plus `/callback` outside the chrome.
- `frontend/index.html` — the Vite HTML shell with the `#root` mount.
- `frontend/vite.config.ts` — dev server host/port, base path and API proxy.
