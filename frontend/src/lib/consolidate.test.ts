import { describe, expect, it } from "vitest";
import type { ConsolidateOutcome } from "../api/types.ts";
import {
  consolidateErrorState,
  consolidateOutcomeRow,
  consolidateOutcomeRows,
  consolidateStageLabel,
  playlistUrl,
} from "./consolidate.ts";

describe("consolidate outcome mapping", () => {
  it("maps every stage to its pt-BR label", () => {
    expect(consolidateStageLabel("discovery")).toBe("descoberta");
    expect(consolidateStageLabel("playlist_create")).toBe("criação da playlist");
    expect(consolidateStageLabel("playlist_read")).toBe("leitura da playlist");
    expect(consolidateStageLabel("playlist_add")).toBe("adição de faixas à playlist");
    expect(consolidateStageLabel("record")).toBe("registro no banco");
  });

  it("builds the Spotify playlist URL from the playlist id", () => {
    expect(playlistUrl("playlist-1")).toBe("https://open.spotify.com/playlist/playlist-1");
  });

  it("maps a succeeded outcome to the new-track count and playlist link", () => {
    const outcome: ConsolidateOutcome = {
      label: "Monstercat",
      status: "succeeded",
      newTrackCount: 2,
      playlistId: "playlist-1",
      failedStage: null,
      error: null,
    };

    expect(consolidateOutcomeRow(outcome)).toEqual({
      label: "Monstercat",
      summary: "2 novas faixas",
      playlistUrl: "https://open.spotify.com/playlist/playlist-1",
      stageLabel: null,
      errorDetail: null,
    });
  });

  it("maps a no_new_tracks outcome to Nada novo with no playlist link", () => {
    const outcome: ConsolidateOutcome = {
      label: "NCS",
      status: "no_new_tracks",
      newTrackCount: 0,
      playlistId: null,
      failedStage: null,
      error: null,
    };

    expect(consolidateOutcomeRow(outcome)).toEqual({
      label: "NCS",
      summary: "Nada novo",
      playlistUrl: null,
      stageLabel: null,
      errorDetail: null,
    });
  });

  it("maps a failed outcome to its pt-BR stage label and stable error detail", () => {
    const outcome: ConsolidateOutcome = {
      label: "Hospital Records",
      status: "failed",
      newTrackCount: 1,
      playlistId: "playlist-2",
      failedStage: "playlist_add",
      error: { code: "upstream_error", detail: "The upstream service failed to respond." },
    };

    expect(consolidateOutcomeRow(outcome)).toEqual({
      label: "Hospital Records",
      summary: "Falhou",
      playlistUrl: null,
      stageLabel: "adição de faixas à playlist",
      errorDetail: "The upstream service failed to respond.",
    });
  });

  it("keeps the outcome rows in response order", () => {
    const rows = consolidateOutcomeRows([
      {
        label: "A",
        status: "succeeded",
        newTrackCount: 1,
        playlistId: "playlist-a",
        failedStage: null,
        error: null,
      },
      {
        label: "B",
        status: "no_new_tracks",
        newTrackCount: 0,
        playlistId: null,
        failedStage: null,
        error: null,
      },
    ]);

    expect(rows.map((row) => row.label)).toEqual(["A", "B"]);
  });

  it("maps bounded error codes to the screen state and falls back to error", () => {
    expect(consolidateErrorState("unauthenticated")).toBe("unauthenticated");
    expect(consolidateErrorState("conflict")).toBe("conflict");
    expect(consolidateErrorState("partial_failure")).toBe("partial_failure");
    expect(consolidateErrorState("upstream_error")).toBe("error");
    expect(consolidateErrorState(null)).toBe("error");
  });
});
