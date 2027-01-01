import { describe, expect, it } from "vitest";
import { parseProblem } from "./problem.ts";

describe("parseProblem", () => {
  it("extracts the bounded code and detail from a ProblemDetail body", () => {
    expect(
      parseProblem("Not Found", {
        type: "about:blank",
        title: "Resource Not Found",
        status: 404,
        detail: "The requested resource was not found.",
        instance: "/track/USRC11700001",
        code: "resource_not_found",
      }),
    ).toEqual({
      code: "resource_not_found",
      message: "The requested resource was not found.",
      outcomes: null,
    });
  });

  it("extracts the outcomes extension from a partial_failure ProblemDetail", () => {
    const outcomes = [
      {
        label: "Monstercat",
        status: "failed",
        newTrackCount: 1,
        playlistId: "playlist-1",
        failedStage: "playlist_add",
        error: { code: "upstream_error", detail: "The upstream service failed to respond." },
      },
    ];
    expect(
      parseProblem("Bad Gateway", {
        type: "about:blank",
        title: "Partial Failure",
        status: 502,
        detail: "Some labels failed to consolidate.",
        instance: "/consolidate",
        code: "partial_failure",
        outcomes,
      }),
    ).toEqual({
      code: "partial_failure",
      message: "Some labels failed to consolidate.",
      outcomes,
    });
  });

  it("ignores a non-array outcomes extension", () => {
    expect(
      parseProblem("Bad Gateway", {
        title: "Partial Failure",
        detail: "Some labels failed to consolidate.",
        code: "partial_failure",
        outcomes: "not-an-array",
      }),
    ).toEqual({
      code: "partial_failure",
      message: "Some labels failed to consolidate.",
      outcomes: null,
    });
  });

  it("falls back to title when detail is absent", () => {
    expect(
      parseProblem("Bad Gateway", { title: "Upstream Error", code: "upstream_error" }),
    ).toEqual({ code: "upstream_error", message: "Upstream Error", outcomes: null });
  });

  it("falls back to the status text when the body is missing or not a ProblemDetail", () => {
    expect(parseProblem("Service Unavailable", null)).toEqual({
      code: null,
      message: "Service Unavailable",
      outcomes: null,
    });
    expect(parseProblem("Internal Server Error", "plain text")).toEqual({
      code: null,
      message: "Internal Server Error",
      outcomes: null,
    });
  });

  it("ignores a non-string code", () => {
    expect(parseProblem("Conflict", { code: 409, detail: "Conflict" })).toEqual({
      code: null,
      message: "Conflict",
      outcomes: null,
    });
  });
});
