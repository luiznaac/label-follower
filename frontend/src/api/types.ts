// Hand-mirrors the label-follower backend DTOs. Keep in sync with
// backend/src/main/kotlin/com/rafaelfo/labelfollower/models/Track.kt and the JSON
// shapes returned by backend/.../api/*Controller.kt — in the SAME commit.
//
// The wire shape is camelCase: the Kotlin data class has no @JsonProperty, so
// Jackson serializes the property names verbatim.

export interface Track {
  name: string;
  isrc: string;
  spotifyId: string;
}

/**
 * RFC 9457 ProblemDetail — the body every backend failure returns, rendered by the one exception
 * advice with the bounded `code` extension. `outcomes` is reserved for the consolidation
 * partial-failure contract.
 */
export interface ProblemDetail {
  type: string;
  title: string;
  status: number;
  detail: string;
  instance: string;
  code: string;
  outcomes?: unknown[];
}

// --- one alias per endpoint -------------------------------------------------

/** GET /track/{isrc} */
export type TrackLookupResponse = Track;

/** GET /introspect/fromTrack/{isrc} — the label's recent catalogue (Set<Track> -> array). */
export type LabelCatalogResponse = Track[];

/** POST /introspect/newTracks/{isrc} — new-only; the backend also persists these server-side. */
export type DiscoverNewTracksResponse = Track[];

/**
 * POST /consolidate — no request body or auth header needed; the backend is permanently
 * authenticated against Spotify (see AuthController / SpotifyUserAuth). Returns HTTP 200 with
 * an EMPTY body: it walks every stored label, creates Spotify playlists, and only logs its
 * progress. No per-label result is returned.
 */
export type ConsolidateResponse = undefined;

export type CandidateStatus = "pending" | "accepted" | "rejected";

export type CandidateTriggerSource = "owner" | "artist" | "search";

/** backend models/LabelCandidate.kt — `label` is the followed label's display name. */
export interface LabelCandidate {
  id: number;
  label: string;
  albumName: string;
  artists: string;
  releaseDate: string;
  spotifyAlbumId: string;
  spotifyTrackId: string | null;
  trackName: string | null;
  reportedLabel: string;
  ownerKeys: string[];
  triggerSource: CandidateTriggerSource;
  status: CandidateStatus;
}

/** GET /label/candidates?status=pending — defaults to pending. */
export type LabelCandidatesResponse = LabelCandidate[];

/** POST /label/candidates/{id}/confirm — both flags default to true when omitted. */
export interface ConfirmCandidateRequest {
  addAlias?: boolean;
  addOwners?: boolean;
}

/** POST /label/candidates/{id}/confirm — 204 with an empty body. */
export type ConfirmCandidateResponse = undefined;

/** POST /label/candidates/{id}/reject — 204 with an empty body. */
export type RejectCandidateResponse = undefined;

/** GET /auth/spotify/status */
export interface SpotifyStatusResponse {
  connected: boolean;
}

/** POST /auth/spotify/exchange */
export interface ExchangeCodeRequest {
  code: string;
  redirectUri: string;
}

/** DELETE /auth/spotify */
export type DisconnectSpotifyResponse = undefined;

/**
 * GET /health — the scaffold's snake_case health contract (docs/observability.md §8), not the
 * camelCase shape the rest of this API uses. The backend serializes it with an explicit
 * SnakeCaseStrategy so the family's probes read the same body everywhere.
 */
export interface HealthCheckResponse {
  service_name: string;
  is_healthy: boolean;
  timestamp: string;
}

/** GET /health/internal — the cheap liveness probe the image HEALTHCHECK calls. */
export interface HealthInternalResponse {
  is_healthy: boolean;
}

// `Label` (backend models/Label.kt) is never serialized by any endpoint, so it is
// intentionally not mirrored here.
