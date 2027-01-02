import { describe, expect, it } from "vitest";
import {
  buildAuthorizeUrl,
  SCOPES,
  spotifyAuthorizeUrl,
  spotifyRedirectUri,
} from "./spotifyAuth.ts";

describe("SCOPES", () => {
  it("requests the playlist read scopes alongside the modify scopes", () => {
    const requested = SCOPES.split(" ");
    expect(requested).toContain("playlist-modify-public");
    expect(requested).toContain("playlist-modify-private");
    expect(requested).toContain("playlist-read-private");
    expect(requested).toContain("playlist-read-collaborative");
  });
});

describe("buildAuthorizeUrl", () => {
  it("targets the supplied authorize endpoint with the authorization-code request", () => {
    const url = new URL(
      buildAuthorizeUrl({
        authorizeUrl: "http://127.0.0.1:8124/authorize",
        clientId: "client-id",
        redirectUri: "http://127.0.0.1:8121/callback",
        scopes: "playlist-modify-public playlist-modify-private",
      }),
    );

    expect(`${url.origin}${url.pathname}`).toBe("http://127.0.0.1:8124/authorize");
    expect(url.searchParams.get("client_id")).toBe("client-id");
    expect(url.searchParams.get("response_type")).toBe("code");
    expect(url.searchParams.get("redirect_uri")).toBe("http://127.0.0.1:8121/callback");
    expect(url.searchParams.get("scope")).toBe("playlist-modify-public playlist-modify-private");
  });

  it("encodes the redirect URI", () => {
    const built = buildAuthorizeUrl({
      authorizeUrl: "https://accounts.spotify.com/authorize",
      clientId: "client-id",
      redirectUri: "http://127.0.0.1:8121/callback",
      scopes: "playlist-modify-public",
    });

    expect(built).toContain("redirect_uri=http%3A%2F%2F127.0.0.1%3A8121%2Fcallback");
  });
});

describe("spotifyAuthorizeUrl", () => {
  it("defaults to Spotify's consent screen with no override", () => {
    expect(spotifyAuthorizeUrl()).toBe("https://accounts.spotify.com/authorize");
  });
});

describe("spotifyRedirectUri", () => {
  it("falls back to the served origin's /callback when no override is set", () => {
    Object.defineProperty(globalThis, "window", {
      value: { location: { origin: "http://127.0.0.1:8121" } },
      configurable: true,
      writable: true,
    });
    try {
      expect(spotifyRedirectUri()).toBe("http://127.0.0.1:8121/callback");
    } finally {
      Reflect.deleteProperty(globalThis, "window");
    }
  });
});
