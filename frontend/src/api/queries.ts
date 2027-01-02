import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { transitionCandidate } from "../lib/candidates.ts";
import { isValidIsrc, normalizeIsrc } from "../lib/isrc.ts";
import { api } from "./client.ts";
import type {
  CandidateStatus,
  ConfirmCandidateRequest,
  LabelCandidate,
  SaveSoundeoConfigRequest,
} from "./types.ts";

export const keys = {
  track: (isrc: string) => ["track", isrc] as const,
  labelCatalog: (isrc: string) => ["introspect", "fromTrack", isrc] as const,
  spotifyStatus: ["auth", "spotify", "status"] as const,
  candidates: (status: CandidateStatus = "pending") => ["label", "candidates", status] as const,
  candidatesAll: ["label", "candidates"] as const,
  soundeoConfig: ["soundeo", "config"] as const,
  soundeoPlaylist: (playlistId: string) => ["soundeo", "playlist", playlistId] as const,
  soundeoLatestRun: ["soundeo", "run", "latest"] as const,
};

export function useTrack(rawIsrc: string) {
  const isrc = normalizeIsrc(rawIsrc);
  return useQuery({
    queryKey: keys.track(isrc),
    queryFn: () => api.getTrack(isrc),
    enabled: isValidIsrc(isrc),
  });
}

export function useLabelCatalog(rawIsrc: string) {
  const isrc = normalizeIsrc(rawIsrc);
  return useQuery({
    queryKey: keys.labelCatalog(isrc),
    queryFn: () => api.getLabelCatalog(isrc),
    enabled: isValidIsrc(isrc),
  });
}

/** POST /introspect/newTracks/{isrc} — a mutation, since it writes on the server. */
export function useDiscoverNewTracks() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (rawIsrc: string) => api.discoverNewTracks(normalizeIsrc(rawIsrc)),
    onSuccess: (_data, rawIsrc) => {
      qc.invalidateQueries({ queryKey: keys.labelCatalog(normalizeIsrc(rawIsrc)) });
    },
  });
}

/** Whether the backend currently holds a working Spotify login. */
export function useSpotifyStatus() {
  return useQuery({
    queryKey: keys.spotifyStatus,
    queryFn: () => api.getSpotifyStatus(),
  });
}

/** Trades an OAuth `code` for a permanent backend Spotify login (see SpotifyCallback.tsx). */
export function useExchangeSpotifyCode() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (params: { code: string; redirectUri: string }) => api.exchangeSpotifyCode(params),
    onSuccess: () => qc.invalidateQueries({ queryKey: keys.spotifyStatus }),
  });
}

/** Forgets the backend's stored Spotify login. */
export function useDisconnectSpotify() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: () => api.disconnectSpotify(),
    onSuccess: () => qc.invalidateQueries({ queryKey: keys.spotifyStatus }),
  });
}

/** POST /consolidate. Requires the backend to already have a Spotify login (useSpotifyStatus). */
export function useConsolidate() {
  return useMutation({
    mutationFn: () => api.consolidate(),
  });
}

/** GET /label/candidates?status=... — defaults to the pending queue. */
export function useCandidates(status: CandidateStatus = "pending") {
  return useQuery({
    queryKey: keys.candidates(status),
    queryFn: () => api.getCandidates(status),
  });
}

export interface ConfirmCandidateVariables {
  candidateId: number;
  flags: ConfirmCandidateRequest;
}

/** POST /label/candidates/{id}/confirm — transitions the row and refreshes the candidate table. */
export function useConfirmCandidate() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: ({ candidateId, flags }: ConfirmCandidateVariables) =>
      api.confirmCandidate(candidateId, flags),
    onSuccess: (_data, { candidateId }) => {
      markDecided(qc, candidateId, "accepted");
      return qc.invalidateQueries({ queryKey: keys.candidatesAll });
    },
  });
}

/** POST /label/candidates/{id}/reject — transitions the row and refreshes the candidate table. */
export function useRejectCandidate() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (candidateId: number) => api.rejectCandidate(candidateId),
    onSuccess: (_data, candidateId) => {
      markDecided(qc, candidateId, "rejected");
      return qc.invalidateQueries({ queryKey: keys.candidatesAll });
    },
  });
}

/** GET /soundeo/config — stored playlist ids resolved live against Spotify. */
export function useSoundeoConfig() {
  return useQuery({
    queryKey: keys.soundeoConfig,
    queryFn: () => api.getSoundeoConfig(),
  });
}

/** GET /soundeo/playlist/{id} — live lookup for a parsed modal field id. */
export function useSoundeoPlaylist(playlistId: string | null) {
  return useQuery({
    queryKey: keys.soundeoPlaylist(playlistId ?? ""),
    queryFn: () => api.lookupSoundeoPlaylist(playlistId ?? ""),
    enabled: playlistId !== null,
    retry: false,
  });
}

/** PUT /soundeo/config — updates the config cache with the resolved save response. */
export function useSaveSoundeoConfig() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: (body: SaveSoundeoConfigRequest) => api.saveSoundeoConfig(body),
    onSuccess: (data) => {
      qc.setQueryData(keys.soundeoConfig, data);
    },
  });
}

/** GET /soundeo/run/latest — the persisted latest run result shown on load. */
export function useSoundeoLatestRun() {
  return useQuery({
    queryKey: keys.soundeoLatestRun,
    queryFn: () => api.getLatestSoundeoRun(),
  });
}

/** POST /soundeo/run — runs the synchronous check and updates the latest-run cache. */
export function useRunSoundeoCheck() {
  const qc = useQueryClient();
  return useMutation({
    mutationFn: () => api.runSoundeoCheck(),
    onSuccess: (data) => {
      qc.setQueryData(keys.soundeoLatestRun, { run: data });
      return qc.invalidateQueries({ queryKey: keys.soundeoConfig });
    },
  });
}

function markDecided(
  qc: ReturnType<typeof useQueryClient>,
  candidateId: number,
  decision: "accepted" | "rejected",
) {
  qc.setQueryData<LabelCandidate[]>(keys.candidates("pending"), (old) =>
    old?.map((candidate) =>
      candidate.id === candidateId ? transitionCandidate(candidate, decision) : candidate,
    ),
  );
}
