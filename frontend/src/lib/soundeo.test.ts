import { describe, expect, it } from "vitest";
import { duplicateRoles, extractPlaylistId } from "./soundeo.ts";

const SOURCE_ID = "4pX2kL9sQe7mN1vT8wYb3C";
const IN_ID = "7rB5nM3dF6hJ2kP9xQwZ4e";

describe("extractPlaylistId", () => {
  it("accepts a raw 22-character playlist id", () => {
    expect(extractPlaylistId(SOURCE_ID)).toBe(SOURCE_ID);
    expect(extractPlaylistId(`  ${SOURCE_ID}  `)).toBe(SOURCE_ID);
  });

  it("extracts the id from an open.spotify.com playlist URL", () => {
    expect(extractPlaylistId(`https://open.spotify.com/playlist/${SOURCE_ID}`)).toBe(SOURCE_ID);
    expect(extractPlaylistId(`https://open.spotify.com/intl-pt/playlist/${SOURCE_ID}?si=abc`)).toBe(
      SOURCE_ID,
    );
  });

  it("extracts the id from a Spotify playlist URI", () => {
    expect(extractPlaylistId(`spotify:playlist:${SOURCE_ID}`)).toBe(SOURCE_ID);
  });

  it("rejects empty, malformed and wrong-length input", () => {
    expect(extractPlaylistId("")).toBeNull();
    expect(extractPlaylistId("   ")).toBeNull();
    expect(extractPlaylistId("not-an-id")).toBeNull();
    expect(extractPlaylistId("4pX2kL9sQe7mN1vT8wYb3")).toBeNull();
    expect(extractPlaylistId(`https://open.spotify.com/playlist/${SOURCE_ID}xx`)).toBeNull();
  });
});

describe("duplicateRoles", () => {
  it("marks every role that shares an id with another field", () => {
    expect(duplicateRoles({ source: SOURCE_ID, inSoundeo: SOURCE_ID, notInSoundeo: null })).toEqual(
      { source: "inSoundeo", inSoundeo: "source" },
    );
  });

  it("returns no duplicates when every resolved id is distinct or absent", () => {
    expect(duplicateRoles({ source: SOURCE_ID, inSoundeo: IN_ID, notInSoundeo: null })).toEqual({});
  });
});
