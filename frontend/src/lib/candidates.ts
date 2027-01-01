import type { CandidateTriggerSource, LabelCandidate } from "../api/types.ts";

export type CandidateDecision = "accepted" | "rejected";

/** Apply a decision to a candidate: a decided candidate never transitions again. */
export function transitionCandidate(
  candidate: LabelCandidate,
  decision: CandidateDecision,
): LabelCandidate {
  if (candidate.status !== "pending") return candidate;
  return { ...candidate, status: decision };
}

export function pendingCandidates(candidates: LabelCandidate[]): LabelCandidate[] {
  return candidates.filter((candidate) => candidate.status === "pending");
}

const EVIDENCE_LABELS: Record<CandidateTriggerSource, string> = {
  owner: "Dono ℗",
  artist: "Elenco de artistas",
  search: "Busca por nome",
};

const EVIDENCE_TONES: Record<CandidateTriggerSource, string> = {
  owner: "border-brand-500/40 bg-brand-500/10 text-brand-400",
  artist: "border-sky-500/40 bg-sky-500/10 text-sky-300",
  search: "border-amber-500/40 bg-amber-500/10 text-amber-300",
};

export function evidenceLabel(triggerSource: CandidateTriggerSource): string {
  return EVIDENCE_LABELS[triggerSource];
}

export function evidenceTone(triggerSource: CandidateTriggerSource): string {
  return EVIDENCE_TONES[triggerSource];
}
