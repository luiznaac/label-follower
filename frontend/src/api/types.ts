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

/** The named consolidation stage a failed label stopped at. */
export type ConsolidateStage =
  "discovery" | "playlist_create" | "playlist_read" | "playlist_add" | "record";

/** The bounded failure a consolidation outcome carries when the label failed. */
export interface ConsolidateOutcomeError {
  code: string;
  detail: string;
}

/** One followed label's consolidation result — flat camelCase, in walk order. */
export interface ConsolidateOutcome {
  label: string;
  status: "succeeded" | "no_new_tracks" | "failed";
  newTrackCount: number;
  playlistId: string | null;
  failedStage: ConsolidateStage | null;
  error: ConsolidateOutcomeError | null;
}

/**
 * RFC 9457 ProblemDetail — the body every backend failure returns, rendered by the one exception
 * advice with the bounded `code` extension. `outcomes` is carried only by the 502
 * `partial_failure` body.
 */
export interface ProblemDetail {
  type: string;
  title: string;
  status: number;
  detail: string;
  instance: string;
  code: string;
  outcomes?: ConsolidateOutcome[];
  field?: string;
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
 * one outcome per followed label in walk order (502 `partial_failure` carries the same
 * outcomes array as a ProblemDetail extension).
 */
export type ConsolidateResponse = { outcomes: ConsolidateOutcome[] };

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

/**
 * Label signature — the identity the Follow flow previews and persists. `artists` are the
 * accepted artist roster ids.
 */
export interface LabelSignature {
  displayName: string;
  aliases: string[];
  ownerKeys: string[];
  artists: string[];
}

/** The resolved track preview — `artists` are the track's credited artist names. */
export interface ResolvedTrack {
  isrc: string;
  name: string;
  spotifyId: string;
  artists: string[];
}

/** GET /label/resolve?input=<isrc|spotify-track-link> — read-only preview. */
export interface ResolveLabelResponse {
  track: ResolvedTrack;
  label: LabelSignature;
  followed: boolean;
}

/** POST /label/follow — body; the backend re-resolves the input server-side. */
export interface FollowLabelRequest {
  input: string;
}

/**
 * A followed label — POST /label/follow returns one and GET /label/followed returns the list.
 * `recordedTrackCount` is the label's recorded catalog track count.
 */
export interface FollowedLabel extends LabelSignature {
  recordedTrackCount: number;
}

/** POST /label/follow — the followed label (idempotent when already followed). */
export type FollowLabelResponse = FollowedLabel;

/** GET /label/followed — read-only list of followed labels. */
export type FollowedLabelsResponse = FollowedLabel[];

/** GET /auth/spotify/status */
export interface SpotifyStatusResponse {
  connected: boolean;
  hasPlaylistReadScopes: boolean;
}

/** A configured Soundeo check playlist: name/count are null when live resolution fails. */
export interface PlaylistRef {
  id: string;
  name: string | null;
  trackCount: number | null;
}

/** GET /soundeo/config and PUT /soundeo/config — unconfigured carries null refs, never defaults. */
export interface SoundeoConfigResponse {
  configured: boolean;
  source: PlaylistRef | null;
  inSoundeo: PlaylistRef | null;
  notInSoundeo: PlaylistRef | null;
}

/** GET /soundeo/playlist/{playlistId} — live-resolved playlist metadata. */
export interface SoundeoPlaylistResponse {
  id: string;
  name: string;
  trackCount: number;
}

/** PUT /soundeo/config */
export interface SaveSoundeoConfigRequest {
  sourcePlaylistId: string;
  inSoundeoPlaylistId: string;
  notInSoundeoPlaylistId: string;
}

export type SoundeoOutcome = "in_soundeo" | "not_in_soundeo" | "unresolved";

export interface SoundeoTrackOutcome {
  spotifyId: string;
  name: string;
  artists: string[];
  outcome: SoundeoOutcome;
  soundeoUrl: string | null;
  reason: string | null;
}

export interface SoundeoRunCounts {
  inSoundeo: number;
  notInSoundeo: number;
  unresolved: number;
}

/** POST /soundeo/run and the `run` member of GET /soundeo/run/latest. */
export interface SoundeoRunResponse {
  id: number;
  status: "open" | "complete" | "failed";
  counts: SoundeoRunCounts;
  outcomes: SoundeoTrackOutcome[];
}

/** GET /soundeo/run/latest — `run` is null when no run has been persisted yet. */
export interface SoundeoLatestRunResponse {
  run: SoundeoRunResponse | null;
}

/** POST /auth/spotify/exchange */
export interface ExchangeCodeRequest {
  code: string;
  redirectUri: string;
}

/** DELETE /auth/spotify */
export type DisconnectSpotifyResponse = undefined;

/**
 * GET /health — the scaffold's snake_case health contract (backend/docs/observability.md §8),
 * not the camelCase shape the rest of this API uses. The backend serializes it with an explicit
 * SnakeCaseStrategy so the family's probes read the same body everywhere.
 */
export interface HealthCheckResponse {
  service_name: string;
  is_healthy: boolean;
  timestamp: string;
}

/** GET /health — one entry per registered health component. */
export type HealthResponse = HealthCheckResponse[];

/** GET /health/internal — the cheap liveness probe the image HEALTHCHECK calls. */
export interface HealthInternalResponse {
  is_healthy: boolean;
}

// `Label` (backend models/Label.kt) is never serialized directly by any endpoint; the follow
// endpoints serialize the `LabelSignature` DTO above, so the domain model is intentionally not
// mirrored here.
