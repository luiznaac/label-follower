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
            instance: "/track/USRC11700001",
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

    const error = await api.getTrack("USRC11700001").catch((caught: unknown) => caught);

    expect(error).toBeInstanceOf(ApiError);
    const apiError = error as ApiError;
    expect(apiError.status).toBe(404);
    expect(apiError.code).toBe("resource_not_found");
    expect(apiError.message).toBe("The requested resource was not found.");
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
  });
});
