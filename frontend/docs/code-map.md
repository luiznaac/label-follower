# Code map

Module → key files → seam index for the `frontend/` lane, plus the app entry points. React 19 + Vite + TypeScript, Tailwind v4-in-CSS, TanStack Query v5 and React Router; `api/` → `components/` → `pages/` → `lib/`. Vocabulary: **module**, **interface**, **seam**, **adapter**.

## Modules

### `src/api` — backend adapter and wire types

**Purpose**: the only place that talks HTTP — the fetch wrapper, the hand-mirrored backend DTOs and the TanStack Query hooks.
**Files**: `frontend/src/api/client.ts`, `frontend/src/api/types.ts`, `frontend/src/api/queries.ts`
**Seam(s)**:

- **DTO mirror** (`api/types.ts`) — mirrors the serialized backend DTOs: `models/LabelCandidate.kt`, the follow DTOs (`LabelSignature`, `ResolvedTrack`, `FollowedLabel`) and the JSON returned by `backend/.../api/*Controller.kt` (camelCase, no `@JsonProperty`, except the snake_case `/health` contract); one alias per endpoint (`ConsolidateResponse`, `SpotifyStatusResponse` with `hasPlaylistReadScopes`, `ExchangeCodeRequest`, `LabelCandidate`/`LabelCandidatesResponse`, `ConfirmCandidateRequest`, `ResolveLabelResponse`, `FollowLabelRequest`/`FollowLabelResponse`/`FollowedLabelsResponse`, `PlaylistRef`/`SoundeoConfigResponse`/`SoundeoPlaylistResponse`/`SaveSoundeoConfigRequest`/`SoundeoRunResponse`/`SoundeoLatestRunResponse`/`SoundeoTrackOutcome`, `HealthResponse`/`HealthInternalResponse`) plus the consolidated per-label outcome mirror (`ConsolidateOutcome`, `ConsolidateStage`, `ConsolidateOutcomeError`) and the RFC 9457 `ProblemDetail` error mirror (`code`, optional `outcomes`, optional `field`). A backend DTO change edits this file in the same commit.
- **Fetch adapter** (`api/client.ts`) — `BASE` is `VITE_API_BASE ?? "/api"`; `ApiError` carries `status`, the bounded `code`, the optional consolidation `outcomes` and the message parsed from the ProblemDetail (`detail ?? title ?? statusText` via `lib/problem.ts`); `request<T>` guards `204` and empty bodies; `resolveLabel` URL-encodes the input query, `followLabel` posts `{ input }`, `getFollowedLabels` reads the followed list; `getCandidates` defaults to `status=pending`, and `confirmCandidate`/`rejectCandidate` issue the per-candidate 204 requests.
- **Query seam** (`api/queries.ts`) — the `keys` factory (`followed`, `spotifyStatus`, `candidates`, `soundeoConfig`, `soundeoPlaylist`, `soundeoLatestRun`) is the cache contract; `useResolveLabel` previews the signature, `useFollowLabel` follows and invalidates `keys.followed`, `useFollowedLabels` reads the followed labels; `useSoundeoConfig`, the keyed lookup `useSoundeoPlaylist(id)`, `useSaveSoundeoConfig` (writes the resolved save response into the config cache), `useSoundeoLatestRun` (the persisted latest board) and `useRunSoundeoCheck` (writes the run result into the latest cache and invalidates the config) serve the Soundeo page; the Spotify status/exchange/disconnect mutations invalidate `keys.spotifyStatus`, and `useConfirmCandidate`/`useRejectCandidate` invalidate the candidate cache prefix after each per-candidate request; `useConfirmCandidate` forwards the optional `addAlias`/`addOwners` flags (`ConfirmCandidateVariables`) to the confirm endpoint.

### `src/pages` — routed screens

**Purpose**: the six screens — dashboard, follow a label, consolidation, candidate confirmation, Soundeo and the OAuth callback.
**Files**: `frontend/src/pages/Dashboard.tsx`, `pages/Follow.tsx`, `pages/Consolidate.tsx`, `pages/LabelCandidates.tsx`, `pages/Soundeo.tsx`, `pages/SpotifyCallback.tsx`
**Seam(s)**:

- **Follow** (`pages/Follow.tsx`) — the `/follow` Seguir um selo screen (variant C dense step flow): Identificar parses the input through `lib/trackInput.ts` and resolves it with `useResolveLabel`, Confirmar previews Selo / Alias / Proprietário ℗ / Artistas with a `Seguir` action (rendering `Já seguindo` when followed) that invalidates the followed list, and Seguidos lists the followed labels with their recorded track count; pt-BR errors come from `lib/follow.ts`; pinned by jsdom render tests (`Follow.test.tsx`).
- **Consolidate** (`pages/Consolidate.tsx`) — the Spotify connection gate (`useSpotifyStatus()` chooses connect vs the consolidate/disconnect controls) plus the result surface: the pending hint, the 200 success summary with the per-label `OutcomeList` and empty copy, the 502 `partial_failure` message with the same list, and the 401 connect flow / 409 conflict message; consumes `lib/consolidate.ts` helpers and is pinned by jsdom render tests (`Consolidate.test.tsx`).
- **Soundeo** (`pages/Soundeo.tsx`) — the `/soundeo` screen (heading `Triagem Soundeo`): gates on Spotify connection and the playlist read scopes (one-time reconnect prompt when missing), blocks the run action with an unconfigured explanation, renders the configured-playlists summary row with live names/counts (attention marker for an unresolved ref), and edits the three playlist ids in a modal where each field parses a raw id or Spotify URL, resolves live (`Verificando no Spotify…` → `✓ name · N faixas`), flags invalid/not-found/duplicate inline, keeps save disabled until all resolve and are distinct, and discards edits on cancel. The synchronous run button shows `Rodando triagem…` while pending; the variant B result board shows the counts, the amber unresolved tray (track, artist, bounded reason and the "continuam na pick; rode de novo para tentar" hint) and the two columns (`No Soundeo` with an `Abrir no Soundeo` link pill per match, `Fora do Soundeo`), hydrated from the persisted latest run on load; bounded run failures map to pt-BR conflict/unconfigured/Soundeo-unavailable/reconnect messages; pinned by jsdom render tests (`Soundeo.test.tsx`).
- **Candidate confirmation** (`pages/LabelCandidates.tsx`) — the `/candidates` dense table (prototype Variant B): `useCandidates()` supplies the pending rows; per-row and bulk confirm/reject issue one request per selected candidate and refresh the pending table; the two confirm-option checkboxes (`Adicionar apelido`, `Adicionar donos ℗`, both checked by default) choose the `addAlias`/`addOwners` flags sent with every confirm; evidence labels and Spotify album/track links come from the candidate row; its render tests run in jsdom (`LabelCandidates.test.tsx`).
- **OAuth callback** (`pages/SpotifyCallback.tsx`) — exchanges the `code` once (`useRef` guard against React StrictMode's double effect) and navigates to `/consolidate`; the backend stores the token.

### `src/components` — chrome and shared widgets

**Purpose**: the layout chrome, status tiles and Spotify connect button.
**Files**: `frontend/src/components/{Layout,StatTile,SpotifyConnectButton}.tsx`
**Seam(s)**:

- **Chrome seam** (`components/Layout.tsx`) — the header nav (`/`, `/follow`, `/consolidate`, `/candidates`, `/soundeo`) and the routed `<Outlet />`.
- **Status tiles** (`components/StatTile.tsx`) — the dashboard tile primitive; `SpotifyConnectButton.tsx` starts the PKCE consent flow.

### `src/lib` — pure helpers and the Spotify redirect

**Purpose**: the unit-tested ISRC/track-input/candidate helpers, ProblemDetail and follow/consolidation outcome mapping, plus the client-side start of the Spotify authorization flow.
**Files**: `frontend/src/lib/isrc.ts`, `lib/isrc.test.ts`, `lib/trackInput.ts`, `lib/trackInput.test.ts`, `lib/follow.ts`, `lib/follow.test.ts`, `lib/problem.ts`, `lib/problem.test.ts`, `lib/consolidate.ts`, `lib/consolidate.test.ts`, `lib/candidates.ts`, `lib/candidates.test.ts`, `lib/soundeo.ts`, `lib/soundeo.test.ts`, `lib/spotifyAuth.ts`
**Seam(s)**:

- **ISRC rule** (`lib/isrc.ts`) — `ISRC_RE` (`^[A-Z]{2}[A-Z0-9]{3}[0-9]{7}$`), `normalizeIsrc` (trim, strip an optional leading `ISRC` label, strip spaces/hyphens, uppercase) and `isValidIsrc`; pinned by `isrc.test.ts` and kept aligned with the backend `Isrc` value type.
- **Track input parser** (`lib/trackInput.ts`) — `parseTrackInput` / `isValidTrackInput` accept a normalized ISRC, a `spotify:track:{id}` URI or an `open.spotify.com/track/{id}` link (locale prefix and query params included) and return null for malformed input; pinned by `trackInput.test.ts` and kept aligned with the backend `TrackInput` parser.
- **Follow error mapping** (`lib/follow.ts`) — `followErrorState`/`followErrorMessage` map bounded error codes and connectivity failures to pt-BR messages, pinned by `follow.test.ts`.
- **ProblemDetail parser** (`lib/problem.ts`) — `parseProblem` extracts the bounded `code`, the `detail ?? title ?? statusText` message and the optional consolidation `outcomes` array from a ProblemDetail body; pinned by `problem.test.ts` and consumed by the fetch adapter.
- **Consolidation outcome mapping** (`lib/consolidate.ts`) — pure per-label row mapping (new-track summary, Spotify playlist URL, pt-BR stage label, error detail) and bounded error-code → screen state mapping; pinned by `consolidate.test.ts`.
- **Candidate state rules** (`lib/candidates.ts`) — `transitionCandidate` (pending → accepted/rejected; a decided candidate never transitions again, so rejected-stays-rejected), `pendingCandidates` and the pt-BR evidence label/tone map; pinned by `candidates.test.ts`.
- **Soundeo parsing** (`lib/soundeo.ts`) — `parsePlaylistId` parses a raw 22-character playlist id, an open.spotify.com URL or a spotify:playlist URI; `duplicateRoles` flags duplicate ids across the three configured fields; `ROLE_LABELS` carries the pt-BR field labels; `soundeoReasonLabel` maps the bounded unresolved reasons to pt-BR text; pinned by `soundeo.test.ts`.
- **Spotify redirect** (`lib/spotifyAuth.ts`) — `SPOTIFY_REDIRECT_URI` (exact-match loopback) and `beginSpotifyLogin()` build the consent URL requesting modify and playlist read scopes; the returned code is exchanged **server-side** through `useExchangeSpotifyCode`. No token is stored in the browser.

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
- `frontend/src/App.tsx` — the route table: `/` under `Layout` (index `Dashboard`, `follow`, `consolidate`, `candidates`, `soundeo`) plus `/callback` outside the chrome.
- `frontend/index.html` — the Vite HTML shell with the `#root` mount.
- `frontend/vite.config.ts` — dev server host/port, base path and API proxy.
