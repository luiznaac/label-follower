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
    ).toEqual({ code: "resource_not_found", message: "The requested resource was not found." });
  });

  it("falls back to title when detail is absent", () => {
    expect(
      parseProblem("Bad Gateway", { title: "Upstream Error", code: "upstream_error" }),
    ).toEqual({ code: "upstream_error", message: "Upstream Error" });
  });

  it("falls back to the status text when the body is missing or not a ProblemDetail", () => {
    expect(parseProblem("Service Unavailable", null)).toEqual({
      code: null,
      message: "Service Unavailable",
    });
    expect(parseProblem("Internal Server Error", "plain text")).toEqual({
      code: null,
      message: "Internal Server Error",
    });
  });

  it("ignores a non-string code", () => {
    expect(parseProblem("Conflict", { code: 409, detail: "Conflict" })).toEqual({
      code: null,
      message: "Conflict",
    });
  });
});
