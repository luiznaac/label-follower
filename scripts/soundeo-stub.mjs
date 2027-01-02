// In-repo Soundeo stub for offline acceptance (docs/runbooks/acceptance.md).
//
// Answers the subset of Soundeo the backend's authenticated web session uses, so a Soundeo check
// runs with no real Soundeo account or network:
//
//   GET  /login   the login form with a hidden CSRF token
//   POST /login   accepts the dev fixture credentials and sets the `snd` session cookie
//   GET  /search  returns a tracklist page for the fixture query, or an empty tracklist
//   GET  /track/*.html  the linked Soundeo track page the result board links to
//   GET  /health  a cheap readiness probe for the runbook
//
// The fixture pair is the dev-only credential the runbook injects as SOUNDEO_EMAIL /
// SOUNDEO_PASSWORD — it only ever works against this stub. Point the API at it with
// SOUNDEO_BASE_URI. Zero dependencies. Run with: node scripts/soundeo-stub.mjs

import { createServer as createHttpServer } from "node:http";
import { pathToFileURL } from "node:url";

export const DEFAULT_PORT = 8125;
export const DEFAULT_EMAIL = "dev-soundeo@example.test";
export const DEFAULT_PASSWORD = "dev-soundeo-password";

export const DEFAULT_ROWS_BY_QUERY = {
  "One Night Technogen": [
    {
      artistLine: "Technogen",
      title: "One Night (Original Mix)",
      urlPath: "/track/fixture-1.html",
    },
  ],
};

export const DEFAULT_UNPARSEABLE_QUERIES = [];

function html(body) {
  return {
    status: 200,
    headers: { "content-type": "text/html; charset=utf-8" },
    body,
  };
}

function json(status, payload) {
  return {
    status,
    headers: { "content-type": "application/json; charset=utf-8" },
    body: JSON.stringify(payload),
  };
}

function formValue(body, key) {
  const form = new URLSearchParams(body);
  return form.get(key);
}

export function createStub({
  email = DEFAULT_EMAIL,
  password = DEFAULT_PASSWORD,
  rowsByQuery = DEFAULT_ROWS_BY_QUERY,
  unparseableQueries = DEFAULT_UNPARSEABLE_QUERIES,
} = {}) {
  const validSessions = new Set();
  let sessionSequence = 0;

  function loginForm() {
    return html(
      [
        "<!doctype html>",
        "<html><body>",
        '<form method="post" action="/login">',
        '<input type="hidden" name="_token" value="csrf-fixture-token">',
        '<input type="email" name="email">',
        '<input type="password" name="password">',
        '<button type="submit">Log in</button>',
        "</form>",
        "</body></html>",
      ].join("\n"),
    );
  }

  function trackPage() {
    return html(
      '<!doctype html><html><body><div class="trackpage">Soundeo track fixture</div></body></html>',
    );
  }

  function handleLogin({ body }) {
    const submittedEmail = formValue(body, "email");
    const submittedPassword = formValue(body, "password");
    if (submittedEmail !== email || submittedPassword !== password) return loginForm();
    sessionSequence += 1;
    const session = `fixture-session-${sessionSequence}`;
    validSessions.add(session);
    return {
      status: 302,
      headers: {
        location: "/",
        "set-cookie": `snd=${session}; Path=/; HttpOnly`,
      },
      body: "",
    };
  }

  function handleSearch({ headers, searchParams }) {
    const cookie = headers.cookie ?? headers.Cookie ?? "";
    const session = cookie
      .split(";")
      .map((part) => part.trim())
      .find((part) => part.startsWith("snd="))
      ?.slice("snd=".length);
    if (!session || !validSessions.has(session)) {
      return { status: 302, headers: { location: "/login" }, body: "" };
    }
    const query = searchParams.get("q") ?? "";
    if (unparseableQueries.includes(query)) {
      return html("<html><body><p>unexpected layout</p></body></html>");
    }
    const rows = rowsByQuery[query] ?? [];
    const items = rows
      .map(
        (row) =>
          `<div class="trackitem"><a href="${row.urlPath}">${row.artistLine} - ${row.title}</a></div>`,
      )
      .join("\n");
    return html(`<html><body><div class="tracklist">${items}</div></body></html>`);
  }

  function handle({ method = "GET", url = "/", headers = {}, body = "" } = {}) {
    const { pathname, searchParams } = new URL(url, "http://stub.local");
    const verb = method.toUpperCase();
    if (pathname === "/health") return json(200, { status: "ok" });
    if (pathname === "/login" && verb === "GET") return loginForm();
    if (pathname === "/login" && verb === "POST") return handleLogin({ body });
    if (pathname === "/search" && verb === "GET") return handleSearch({ headers, searchParams });
    if (verb === "GET" && /^\/track\/.+\.html$/.test(pathname)) return trackPage();
    return json(404, { error: "not found" });
  }

  return { handle };
}

export function createServer({ stub = createStub() } = {}) {
  return createHttpServer((request, response) => {
    let body = "";
    request.setEncoding("utf8");
    request.on("data", (chunk) => {
      body += chunk;
    });
    request.on("end", () => {
      const result = stub.handle({
        method: request.method,
        url: request.url,
        headers: request.headers,
        body,
      });
      if (response.writableEnded || response.destroyed) return;
      response.writeHead(result.status, result.headers);
      response.end(result.body);
    });
  });
}

const isMain = process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href;
function parseUnparseableQueries(raw) {
  if (raw == null || raw === "") return DEFAULT_UNPARSEABLE_QUERIES;
  let parsed;
  try {
    parsed = JSON.parse(raw);
  } catch {
    throw new Error("SOUNDEO_STUB_UNPARSEABLE_QUERIES must be valid JSON");
  }
  if (!Array.isArray(parsed) || parsed.some((query) => typeof query !== "string")) {
    throw new Error("SOUNDEO_STUB_UNPARSEABLE_QUERIES must be a JSON array of strings");
  }
  return parsed;
}

if (isMain) {
  const host = "127.0.0.1";
  const port = Number(process.env.SOUNDEO_STUB_PORT ?? DEFAULT_PORT);
  const stub = createStub({
    unparseableQueries: parseUnparseableQueries(process.env.SOUNDEO_STUB_UNPARSEABLE_QUERIES),
  });
  createServer({ stub }).listen(port, host, () => {
    console.log(`soundeo-stub listening on http://${host}:${port}`);
  });
}
