import { describe, expect, it } from "vitest";
import { duplicateRoles, parsePlaylistId, ROLE_LABELS, soundeoReasonLabel } from "./soundeo.ts";

describe("parsePlaylistId", () => {
  const id = "4pX2kL9sQe7mN1vT8wYb3C";

  it("accepts a raw 22-character playlist id", () => {
    expect(parsePlaylistId(id)).toBe(id);
    expect(parsePlaylistId(`  ${id}  `)).toBe(id);
  });

  it("extracts the id from an open.spotify.com playlist URL", () => {
    expect(parsePlaylistId(`https://open.spotify.com/playlist/${id}?si=abc123`)).toBe(id);
    expect(parsePlaylistId(`https://open.spotify.com/intl-pt/playlist/${id}`)).toBe(id);
  });

  it("rejects unparseable input", () => {
    expect(parsePlaylistId("")).toBeNull();
    expect(parsePlaylistId("   ")).toBeNull();
    expect(parsePlaylistId("short")).toBeNull();
    expect(parsePlaylistId("https://open.spotify.com/album/4pX2kL9sQe7mN1vT8wYb3C")).toBeNull();
    expect(parsePlaylistId("https://open.spotify.com/playlist/short")).toBeNull();
  });
});

describe("duplicateRoles", () => {
  const a = "4pX2kL9sQe7mN1vT8wYb3C";
  const b = "7rB5nM3dF6hJ2kP9xQwZ4e";
  const c = "2sW8cV4gT1yH6uJ3zXaN7m";

  it("returns no duplicates for three distinct ids", () => {
    expect(duplicateRoles({ source: a, inSoundeo: b, notInSoundeo: c })).toEqual({});
  });

  it("names the duplicate counterpart for both colliding fields", () => {
    expect(duplicateRoles({ source: a, inSoundeo: a, notInSoundeo: c })).toEqual({
      source: "inSoundeo",
      inSoundeo: "source",
    });
  });

  it("ignores unresolved fields", () => {
    expect(duplicateRoles({ source: a, inSoundeo: null, notInSoundeo: a })).toEqual({
      source: "notInSoundeo",
      notInSoundeo: "source",
    });
  });
});

describe("role labels", () => {
  it("are pt-BR", () => {
    expect(ROLE_LABELS).toEqual({
      source: "Origem",
      inSoundeo: "No Soundeo",
      notInSoundeo: "Fora do Soundeo",
    });
  });
});

describe("soundeoReasonLabel", () => {
  it("maps the bounded reasons to pt-BR labels", () => {
    expect(soundeoReasonLabel("unparseable_page")).toBe("Resposta do Soundeo não pôde ser lida");
    expect(soundeoReasonLabel("transport_failure")).toBe("Falha de conexão com o Soundeo");
    expect(soundeoReasonLabel("upstream_error")).toBe("Falha ao mover a faixa");
  });

  it("falls back to a generic pt-BR message for unknown or missing reasons", () => {
    expect(soundeoReasonLabel(null)).toBe("Não foi possível verificar a faixa");
    expect(soundeoReasonLabel("something_else")).toBe("Não foi possível verificar a faixa");
  });
});
