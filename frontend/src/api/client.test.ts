import { afterEach, describe, expect, it, vi } from "vitest";
import { ApiError, api } from "./client.ts";

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("ApiError from a ProblemDetail response", () => {
  it("carries the bounded code and detail message", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(
        new Response(
          JSON.stringify({
            type: "about:blank",
            title: "Resource Not Found",
            status: 404,
            detail: "The requested resource was not found.",
            instance: "/label/resolve",
            code: "resource_not_found",
          }),
          {
            status: 404,
            statusText: "Not Found",
            headers: { "Content-Type": "application/problem+json" },
          },
        ),
      ),
    );

    const error = await api.resolveLabel("USRC11700001").catch((caught: unknown) => caught);

    expect(error).toBeInstanceOf(ApiError);
    const apiError = error as ApiError;
    expect(apiError.status).toBe(404);
    expect(apiError.code).toBe("resource_not_found");
    expect(apiError.message).toBe("The requested resource was not found.");
    expect(apiError.outcomes).toBeNull();
  });

  it("carries the outcomes array from a partial_failure ProblemDetail", async () => {
    const outcomes = [
      {
        label: "Monstercat",
        status: "failed",
        newTrackCount: 1,
        playlistId: "playlist-1",
        failedStage: "playlist_add",
        error: { code: "upstream_error", detail: "The upstream service failed to respond." },
      },
      {
        label: "NCS",
        status: "no_new_tracks",
        newTrackCount: 0,
        playlistId: null,
        failedStage: null,
        error: null,
      },
    ];
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(
        new Response(
          JSON.stringify({
            type: "about:blank",
            title: "Partial Failure",
            status: 502,
            detail: "Some labels failed to consolidate.",
            instance: "/consolidate",
            code: "partial_failure",
            outcomes,
          }),
          {
            status: 502,
            statusText: "Bad Gateway",
            headers: { "Content-Type": "application/problem+json" },
          },
        ),
      ),
    );

    const error = await api.consolidate().catch((caught: unknown) => caught);

    expect(error).toBeInstanceOf(ApiError);
    const apiError = error as ApiError;
    expect(apiError.status).toBe(502);
    expect(apiError.code).toBe("partial_failure");
    expect(apiError.message).toBe("Some labels failed to consolidate.");
    expect(apiError.outcomes).toEqual(outcomes);
  });

  it("falls back to the status text when the failure has no ProblemDetail body", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(
        new Response("<html>bad gateway</html>", {
          status: 502,
          statusText: "Bad Gateway",
          headers: { "Content-Type": "text/html" },
        }),
      ),
    );

    const error = await api.consolidate().catch((caught: unknown) => caught);

    expect(error).toBeInstanceOf(ApiError);
    const apiError = error as ApiError;
    expect(apiError.status).toBe(502);
    expect(apiError.code).toBeNull();
    expect(apiError.message).toBe("Bad Gateway");
    expect(apiError.outcomes).toBeNull();
  });
});

describe("follow endpoints", () => {
  it("resolves a label preview with the input URL-encoded in the query", async () => {
    const preview = {
      track: {
        isrc: "USRC11700001",
        name: "Track One",
        spotifyId: "trk-1",
        artists: ["Artist One"],
      },
      label: {
        displayName: "Monstercat",
        aliases: ["Monstercat"],
        ownerKeys: ["monstercat"],
        artists: ["artist-1"],
      },
      followed: false,
    };
    const fetchMock = vi.fn().mockResolvedValue(
      new Response(JSON.stringify(preview), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      }),
    );
    vi.stubGlobal("fetch", fetchMock);

    const result = await api.resolveLabel("https://open.spotify.com/track/trk-1?si=abc");

    expect(fetchMock.mock.calls[0]?.[0]).toBe(
      `/api/label/resolve?input=${encodeURIComponent("https://open.spotify.com/track/trk-1?si=abc")}`,
    );
    expect(result).toEqual(preview);
  });

  it("posts the follow input as JSON", async () => {
    const followed = {
      displayName: "Monstercat",
      aliases: ["Monstercat"],
      ownerKeys: ["monstercat"],
      artists: ["artist-1"],
      recordedTrackCount: 0,
    };
    const fetchMock = vi.fn().mockResolvedValue(
      new Response(JSON.stringify(followed), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      }),
    );
    vi.stubGlobal("fetch", fetchMock);

    const result = await api.followLabel("USRC11700001");

    const call = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(call[0]).toBe("/api/label/follow");
    expect(call[1].method).toBe("POST");
    expect(JSON.parse(String(call[1].body))).toEqual({ input: "USRC11700001" });
    expect(result).toEqual(followed);
  });

  it("lists followed labels", async () => {
    const fetchMock = vi.fn().mockResolvedValue(
      new Response(JSON.stringify([]), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      }),
    );
    vi.stubGlobal("fetch", fetchMock);

    await api.getFollowedLabels();

    expect(fetchMock.mock.calls[0]?.[0]).toBe("/api/label/followed");
  });
});

describe("candidate endpoints", () => {
  it("lists candidates with the status filter, defaulting to pending", async () => {
    const fetchMock = vi.fn().mockResolvedValue(
      new Response(JSON.stringify([]), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      }),
    );
    vi.stubGlobal("fetch", fetchMock);

    await api.getCandidates();

    expect(fetchMock.mock.calls[0]?.[0]).toBe("/api/label/candidates?status=pending");
  });

  it("confirms a candidate with an empty JSON body when no flags are given", async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal("fetch", fetchMock);

    await api.confirmCandidate(7);

    const call = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(call[0]).toBe("/api/label/candidates/7/confirm");
    expect(call[1].method).toBe("POST");
    expect(call[1].body).toBe("{}");
  });

  it("forwards explicit confirm flags", async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal("fetch", fetchMock);

    await api.confirmCandidate(7, { addAlias: false, addOwners: true });

    const call = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(JSON.parse(String(call[1].body))).toEqual({ addAlias: false, addOwners: true });
  });

  it("rejects a candidate with POST and no body", async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response(null, { status: 204 }));
    vi.stubGlobal("fetch", fetchMock);

    await api.rejectCandidate(7);

    const call = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(call[0]).toBe("/api/label/candidates/7/reject");
    expect(call[1].method).toBe("POST");
    expect(call[1].body).toBeUndefined();
  });
});
