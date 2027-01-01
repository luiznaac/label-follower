import type { ProblemDetail } from "../api/types.ts";

export interface ParsedProblem {
  code: string | null;
  message: string;
}

/**
 * Parses a ProblemDetail body into the bounded `code` and the display message, falling back to
 * the HTTP status text when the body is missing or not a ProblemDetail.
 */
export function parseProblem(statusText: string, body: unknown): ParsedProblem {
  if (typeof body !== "object" || body === null) {
    return { code: null, message: statusText };
  }
  const problem = body as Partial<ProblemDetail>;
  const code = typeof problem.code === "string" ? problem.code : null;
  const detail = typeof problem.detail === "string" ? problem.detail : undefined;
  const title = typeof problem.title === "string" ? problem.title : undefined;
  return { code, message: detail ?? title ?? statusText };
}
