import type { ConsolidateOutcome, ConsolidateStage } from "../api/types.ts";

const PLAYLIST_URL_PREFIX = "https://open.spotify.com/playlist/";

const STAGE_LABELS: Record<ConsolidateStage, string> = {
  discovery: "descoberta",
  playlist_create: "criação da playlist",
  playlist_read: "leitura da playlist",
  playlist_add: "adição de faixas à playlist",
  record: "registro no banco",
};

export type ConsolidateErrorState = "unauthenticated" | "conflict" | "partial_failure" | "error";

export interface ConsolidateOutcomeRow {
  label: string;
  summary: string;
  playlistUrl: string | null;
  stageLabel: string | null;
  errorDetail: string | null;
}

export function playlistUrl(playlistId: string): string {
  return `${PLAYLIST_URL_PREFIX}${playlistId}`;
}

export function consolidateStageLabel(stage: ConsolidateStage): string {
  return STAGE_LABELS[stage];
}

export function consolidateOutcomeRow(outcome: ConsolidateOutcome): ConsolidateOutcomeRow {
  if (outcome.status === "succeeded") {
    return {
      label: outcome.label,
      summary: `${outcome.newTrackCount} novas faixas`,
      playlistUrl: outcome.playlistId ? playlistUrl(outcome.playlistId) : null,
      stageLabel: null,
      errorDetail: null,
    };
  }
  if (outcome.status === "no_new_tracks") {
    return {
      label: outcome.label,
      summary: "Nada novo",
      playlistUrl: null,
      stageLabel: null,
      errorDetail: null,
    };
  }
  return {
    label: outcome.label,
    summary: "Falhou",
    playlistUrl: null,
    stageLabel: outcome.failedStage ? consolidateStageLabel(outcome.failedStage) : null,
    errorDetail: outcome.error?.detail ?? null,
  };
}

export function consolidateOutcomeRows(outcomes: ConsolidateOutcome[]): ConsolidateOutcomeRow[] {
  return outcomes.map(consolidateOutcomeRow);
}

export function consolidateErrorState(code: string | null): ConsolidateErrorState {
  if (code === "unauthenticated") return "unauthenticated";
  if (code === "conflict") return "conflict";
  if (code === "partial_failure") return "partial_failure";
  return "error";
}
