import { describe, expect, it } from "vitest";
import { isValidTrackInput, parseTrackInput } from "./trackInput.ts";

describe("parseTrackInput", () => {
  it("parses an ISRC with the existing normalization rule", () => {
    for (const raw of ["USRC11700001", "  us-rc1-17-00001  ", "ISRC US-RC1-17-00001"]) {
      expect(parseTrackInput(raw)).toEqual({ kind: "isrc", value: "USRC11700001" });
    }
  });

  it("parses a Spotify track link or URI", () => {
    const id = "4uLU6hMCjMI75M1A2tKUQC";
    const cases = [
      "spotify:track:4uLU6hMCjMI75M1A2tKUQC",
      "https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC",
      "https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC?si=abc123",
      "https://open.spotify.com/intl-pt/track/4uLU6hMCjMI75M1A2tKUQC",
      "https://open.spotify.com/intl-pt/track/4uLU6hMCjMI75M1A2tKUQC?si=abc123&utm_source=copy-link",
      "https://open.spotify.com/pt-BR/track/4uLU6hMCjMI75M1A2tKUQC",
      "  https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC  ",
      "spotify:track:trk-ncs-1",
      "https://open.spotify.com/track/trk-ncs-1",
    ];
    for (const raw of cases) {
      const expected = raw.includes("trk-ncs-1") ? "trk-ncs-1" : id;
      expect(parseTrackInput(raw)).toEqual({ kind: "spotifyId", value: expected });
    }
  });

  it("rejects malformed input", () => {
    const invalid = [
      "",
      "   ",
      "not-a-track",
      "spotify:track:",
      "spotify:track:bad id",
      "spotify:album:4uLU6hMCjMI75M1A2tKUQC",
      "https://open.spotify.com/album/4uLU6hMCjMI75M1A2tKUQC",
      "https://open.spotify.com/track/",
      "https://open.spotify.com/track/bad/id",
      "https://open.spotify.com/intl-pt/album/4uLU6hMCjMI75M1A2tKUQC",
      "https://example.com/track/4uLU6hMCjMI75M1A2tKUQC",
      "open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC",
    ];
    for (const raw of invalid) {
      expect(parseTrackInput(raw)).toBeNull();
    }
  });
});

describe("isValidTrackInput", () => {
  it("accepts ISRCs and Spotify track links and rejects malformed input", () => {
    expect(isValidTrackInput("USRC11700001")).toBe(true);
    expect(isValidTrackInput("https://open.spotify.com/track/trk-ncs-1")).toBe(true);
    expect(isValidTrackInput("not-a-track")).toBe(false);
    expect(isValidTrackInput("")).toBe(false);
  });
});
