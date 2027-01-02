import assert from "node:assert/strict";
import { test } from "node:test";
import {
  createStub,
  DEFAULT_EMAIL,
  DEFAULT_PASSWORD,
  DEFAULT_ROWS_BY_QUERY,
} from "./soundeo-stub.mjs";

function call(stub, method, url, { headers = {}, body = "" } = {}) {
  return stub.handle({ method, url, headers, body });
}

function login(stub) {
  const response = call(stub, "POST", "/login", {
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ email: DEFAULT_EMAIL, password: DEFAULT_PASSWORD }).toString(),
  });
  assert.equal(response.status, 302);
  return response.headers["set-cookie"].split(";")[0];
}

test("health reports ok", () => {
  const response = call(createStub(), "GET", "/health");
  assert.equal(response.status, 200);
  assert.deepEqual(JSON.parse(response.body), { status: "ok" });
});

test("the login form carries the hidden CSRF token and the login sets the snd cookie", () => {
  const stub = createStub();
  const form = call(stub, "GET", "/login");
  assert.equal(form.status, 200);
  assert.match(form.body, /name="_token"/);

  const cookie = login(stub);
  assert.match(cookie, /^snd=fixture-session-/);

  const rejected = call(stub, "POST", "/login", {
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ email: DEFAULT_EMAIL, password: "wrong" }).toString(),
  });
  assert.equal(rejected.status, 200);
  assert.equal(rejected.headers["set-cookie"], undefined);
});

test("search requires the session cookie and returns the fixture tracklist rows", () => {
  const stub = createStub();
  const anonymous = call(stub, "GET", "/search?q=One%20Night%20Technogen");
  assert.equal(anonymous.status, 302);

  const cookie = login(stub);
  const query = Object.keys(DEFAULT_ROWS_BY_QUERY)[0];
  const found = call(stub, "GET", `/search?q=${encodeURIComponent(query)}`, {
    headers: { cookie },
  });
  assert.equal(found.status, 200);
  assert.match(found.body, /class="tracklist"/);
  assert.match(found.body, /class="trackitem"/);
  assert.match(found.body, /href="\/track\/fixture-1\.html"/);

  const empty = call(stub, "GET", "/search?q=unknown", { headers: { cookie } });
  assert.equal(empty.status, 200);
  assert.doesNotMatch(empty.body, /trackitem/);
});

test("the acceptance journey fixture query returns the linked Soundeo track row", () => {
  const stub = createStub();
  const cookie = login(stub);

  const found = call(stub, "GET", `/search?q=${encodeURIComponent("One Night Technogen")}`, {
    headers: { cookie },
  });
  assert.equal(found.status, 200);
  assert.match(
    found.body,
    /<a href="\/track\/fixture-1\.html">Technogen - One Night \(Original Mix\)<\/a>/,
  );
});

test("the linked Soundeo track page is served for the acceptance link pill", () => {
  const response = call(createStub(), "GET", "/track/fixture-1.html");
  assert.equal(response.status, 200);
  assert.match(response.body, /class="trackpage"/);
});

test("configured queries return an unparseable page without tracklist rows", () => {
  const stub = createStub({ unparseableQueries: ["Broken Lookup Broken Artist"] });
  const cookie = login(stub);

  const broken = call(stub, "GET", "/search?q=Broken%20Lookup%20Broken%20Artist", {
    headers: { cookie },
  });
  assert.equal(broken.status, 200);
  assert.doesNotMatch(broken.body, /class="tracklist"/);
  assert.doesNotMatch(broken.body, /trackitem/);
});
