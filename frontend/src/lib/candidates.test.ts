import { describe, expect, it } from "vitest";
import type { LabelCandidate } from "../api/types.ts";
import { evidenceLabel, pendingCandidates, transitionCandidate } from "./candidates.ts";

const candidate: LabelCandidate = {
  id: 7,
  label: "Monstercat",
  albumName: "Uncaged Vol. 1",
  artists: "Artist A, Artist B",
  releaseDate: "2026-12-01",
  spotifyAlbumId: "album-1",
  spotifyTrackId: "track-1",
  trackName: "Surface",
  reportedLabel: "Different Label",
  ownerKeys: ["monstercat"],
  triggerSource: "owner",
  status: "pending",
};

describe("candidate state transitions", () => {
  it("moves a pending candidate to accepted", () => {
    const accepted = transitionCandidate(candidate, "accepted");

    expect(accepted.status).toBe("accepted");
    expect(accepted.id).toBe(candidate.id);
  });

  it("moves a pending candidate to rejected", () => {
    expect(transitionCandidate(candidate, "rejected").status).toBe("rejected");
  });

  it("keeps a rejected candidate rejected", () => {
    const rejected = transitionCandidate(candidate, "rejected");

    expect(transitionCandidate(rejected, "accepted").status).toBe("rejected");
    expect(transitionCandidate(rejected, "rejected").status).toBe("rejected");
  });

  it("keeps an accepted candidate accepted", () => {
    const accepted = transitionCandidate(candidate, "accepted");

    expect(transitionCandidate(accepted, "rejected").status).toBe("accepted");
  });

  it("keeps only pending candidates in the pending table", () => {
    const list = [
      candidate,
      { ...candidate, id: 8, status: "accepted" as const },
      { ...candidate, id: 9, status: "rejected" as const },
    ];

    expect(pendingCandidates(list).map((item) => item.id)).toEqual([7]);
  });
});

describe("evidence labels", () => {
  it("maps each trigger source to its pt-BR label", () => {
    expect(evidenceLabel("owner")).toBe("Dono ℗");
    expect(evidenceLabel("artist")).toBe("Elenco de artistas");
    expect(evidenceLabel("search")).toBe("Busca por nome");
  });
});
