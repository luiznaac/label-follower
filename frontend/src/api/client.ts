import { parseProblem } from "../lib/problem.ts";
import type {
  CandidateStatus,
  ConfirmCandidateRequest,
  ConfirmCandidateResponse,
  ConsolidateOutcome,
  ConsolidateResponse,
  DisconnectSpotifyResponse,
  ExchangeCodeRequest,
  FollowedLabelsResponse,
  FollowLabelResponse,
  LabelCandidatesResponse,
  RejectCandidateResponse,
  ResolveLabelResponse,
  SaveSoundeoConfigRequest,
  SoundeoConfigResponse,
  SoundeoLatestRunResponse,
  SoundeoPlaylistResponse,
  SoundeoRunResponse,
  SpotifyStatusResponse,
} from "./types.ts";

const BASE = (import.meta.env.VITE_API_BASE ?? "/api").replace(/\/$/, "");

export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly code: string | null,
    message: string,
    readonly outcomes: ConsolidateOutcome[] | null = null,
  ) {
    super(message);
    this.name = "ApiError";
  }
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const res = await fetch(`${BASE}${path}`, {
    ...init,
    headers: { "Content-Type": "application/json", ...init?.headers },
  });

  if (!res.ok) {
    let body: unknown;
    try {
      body = await res.json();
    } catch {
      body = undefined;
    }
    const problem = parseProblem(res.statusText, body);
    throw new ApiError(res.status, problem.code, problem.message, problem.outcomes);
  }

  // Some endpoints return 204 or an empty body; guard .json().
  if (res.status === 204) return undefined as T;
  const text = await res.text();
  return (text ? JSON.parse(text) : undefined) as T;
}

export const api = {
  /** GET /label/resolve?input=... — read-only preview of the track and label signature. */
  resolveLabel(input: string): Promise<ResolveLabelResponse> {
    return request(`/label/resolve?input=${encodeURIComponent(input)}`);
  },

  /** POST /label/follow — re-resolves the input server-side and follows the label. */
  followLabel(input: string): Promise<FollowLabelResponse> {
    return request("/label/follow", {
      method: "POST",
      body: JSON.stringify({ input }),
    });
  },

  /** GET /label/followed — the followed labels with their recorded track counts. */
  getFollowedLabels(): Promise<FollowedLabelsResponse> {
    return request("/label/followed");
  },

  /**
   * POST /consolidate. The backend is permanently authenticated against Spotify server-side —
   * no token to pass here anymore.
   */
  consolidate(): Promise<ConsolidateResponse> {
    return request("/consolidate", { method: "POST" });
  },

  /** GET /label/candidates?status=... — defaults to pending. */
  getCandidates(status: CandidateStatus = "pending"): Promise<LabelCandidatesResponse> {
    return request(`/label/candidates?status=${encodeURIComponent(status)}`);
  },

  /** POST /label/candidates/{id}/confirm — both flags default to true when omitted. */
  confirmCandidate(
    candidateId: number,
    body: ConfirmCandidateRequest = {},
  ): Promise<ConfirmCandidateResponse> {
    return request(`/label/candidates/${candidateId}/confirm`, {
      method: "POST",
      body: JSON.stringify(body),
    });
  },

  /** POST /label/candidates/{id}/reject — 204, no body. */
  rejectCandidate(candidateId: number): Promise<RejectCandidateResponse> {
    return request(`/label/candidates/${candidateId}/reject`, { method: "POST" });
  },

  /** GET /auth/spotify/status */
  getSpotifyStatus(): Promise<SpotifyStatusResponse> {
    return request("/auth/spotify/status");
  },

  /** POST /auth/spotify/exchange — trades the OAuth `code` for a permanent backend login. */
  exchangeSpotifyCode(body: ExchangeCodeRequest): Promise<void> {
    return request("/auth/spotify/exchange", {
      method: "POST",
      body: JSON.stringify(body),
    });
  },

  /** DELETE /auth/spotify — forgets the backend's stored Spotify login. */
  disconnectSpotify(): Promise<DisconnectSpotifyResponse> {
    return request("/auth/spotify", { method: "DELETE" });
  },

  /** GET /soundeo/config — stored playlists resolved live; unconfigured has null refs. */
  getSoundeoConfig(): Promise<SoundeoConfigResponse> {
    return request("/soundeo/config");
  },

  /** GET /soundeo/playlist/{playlistId} — live lookup for the config modal's field status. */
  lookupSoundeoPlaylist(playlistId: string): Promise<SoundeoPlaylistResponse> {
    return request(`/soundeo/playlist/${encodeURIComponent(playlistId)}`);
  },

  /** PUT /soundeo/config — validates and persists the three playlist ids. */
  saveSoundeoConfig(body: SaveSoundeoConfigRequest): Promise<SoundeoConfigResponse> {
    return request("/soundeo/config", {
      method: "PUT",
      body: JSON.stringify(body),
    });
  },

  /** POST /soundeo/run — synchronous one-pass check; may run for a long time. */
  runSoundeoCheck(): Promise<SoundeoRunResponse> {
    return request("/soundeo/run", { method: "POST" });
  },

  /** GET /soundeo/run/latest — the persisted latest run result (or null). */
  getLatestSoundeoRun(): Promise<SoundeoLatestRunResponse> {
    return request("/soundeo/run/latest");
  },
};
