import assert from "node:assert/strict";
import { test } from "node:test";
import { createServer, createStub, DEFAULT_CLIENT_ID, DEFAULT_CLIENT_SECRET } from "./spotify-stub.mjs";

const AUTH = `Basic ${Buffer.from(`${DEFAULT_CLIENT_ID}:${DEFAULT_CLIENT_SECRET}`).toString("base64")}`;
const BAD_AUTH = `Basic ${Buffer.from(`${DEFAULT_CLIENT_ID}:wrong`).toString("base64")}`;
const BEARER = { authorization: "Bearer dev-access-token" };

function call(stub, method, url, { headers = {}, body = "" } = {}) {
  const response = stub.handle({ method, url, headers, body });
  return { ...response, json: response.body ? JSON.parse(response.body) : null };
}

function token(stub, form, authorization = AUTH) {
  return call(stub, "POST", "/api/token", {
    headers: { authorization, "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams(form).toString(),
  });
}

test("health reports ok", () => {
  const stub = createStub();
  const response = call(stub, "GET", "/health");
  assert.equal(response.status, 200);
  assert.deepEqual(response.json, { status: "ok" });
});

test("client-credentials grant accepts the dev fixture secret and rejects a wrong one", () => {
  const stub = createStub();
  const ok = token(stub, { grant_type: "client_credentials" });
  assert.equal(ok.status, 200);
  assert.equal(ok.json.token_type, "Bearer");
  assert.ok(ok.json.access_token);

  const denied = token(stub, { grant_type: "client_credentials" }, BAD_AUTH);
  assert.equal(denied.status, 401);
});

test("authorization_code grant returns a refresh token, refresh_token grant mints an access token", () => {
  const stub = createStub();
  const exchanged = token(stub, {
    grant_type: "authorization_code",
    code: "dev-authorization-code",
    redirect_uri: "http://127.0.0.1:8121/callback",
  });
  assert.equal(exchanged.status, 200);
  assert.ok(exchanged.json.access_token);
  assert.ok(exchanged.json.refresh_token);

  const refreshed = token(stub, {
    grant_type: "refresh_token",
    refresh_token: exchanged.json.refresh_token,
  });
  assert.equal(refreshed.status, 200);
  assert.ok(refreshed.json.access_token);
});

test("authorize redirects to the callback with a code and preserves state", () => {
  const stub = createStub();
  const response = call(
    stub,
    "GET",
    "/authorize?response_type=code&client_id=x&redirect_uri=http%3A%2F%2F127.0.0.1%3A8121%2Fcallback&state=abc",
  );
  assert.equal(response.status, 302);
  const location = new URL(response.headers.location);
  assert.equal(`${location.origin}${location.pathname}`, "http://127.0.0.1:8121/callback");
  assert.ok(location.searchParams.get("code"));
  assert.equal(location.searchParams.get("state"), "abc");
});

test("authorize without a redirect_uri is a bad request", () => {
  const stub = createStub();
  const response = call(stub, "GET", "/authorize?response_type=code");
  assert.equal(response.status, 400);
});

test("search by isrc returns the fixture track with its album id", () => {
  const stub = createStub();
  const response = call(stub, "GET", "/v1/search?q=isrc%3AUSNC10000001&type=track", { headers: BEARER });
  assert.equal(response.status, 200);
  assert.equal(response.json.tracks.total, 1);
  const [track] = response.json.tracks.items;
  assert.equal(track.external_ids.isrc, "USNC10000001");
  assert.equal(track.album.id, "album-ncs-1");
});

test("search by label returns that label's albums", () => {
  const stub = createStub();
  const response = call(
    stub,
    "GET",
    `/v1/search?q=label%3A%22Monstercat%22&type=album&limit=50&offset=0`,
    { headers: BEARER },
  );
  assert.equal(response.status, 200);
  assert.equal(response.json.albums.total, 2);
  assert.equal(response.json.albums.items.length, 2);
});

test("albums by id include tracks and copyrights, tracks by id include the isrc", () => {
  const stub = createStub();
  const albums = call(stub, "GET", "/v1/albums?ids=album-mon-1,album-mon-2", { headers: BEARER });
  assert.equal(albums.status, 200);
  assert.equal(albums.json.albums.length, 2);
  const first = albums.json.albums[0];
  assert.equal(first.label, "Monstercat");
  assert.equal(first.copyrights[0].text, "2023 Monstercat");
  assert.equal(first.tracks.items.length, 1);

  const tracks = call(stub, "GET", "/v1/tracks?ids=trk-mon-1,trk-mon-2", { headers: BEARER });
  assert.equal(tracks.status, 200);
  assert.deepEqual(
    tracks.json.tracks.map((track) => track.external_ids.isrc).sort(),
    ["CAMON2300001", "CAMON2300002"],
  );
});

test("me returns the fixture user id", () => {
  const stub = createStub();
  const response = call(stub, "GET", "/v1/me", { headers: BEARER });
  assert.equal(response.status, 200);
  assert.deepEqual(response.json, { id: "dev-user" });
});

test("playlist creation and track appending are recorded for evidence", () => {
  const stub = createStub();
  const created = call(stub, "POST", "/v1/users/dev-user/playlists", {
    headers: BEARER,
    body: JSON.stringify({ name: "acceptance" }),
  });
  assert.equal(created.status, 201);
  const playlistId = created.json.id;

  const appended = call(stub, "POST", `/v1/playlists/${playlistId}/tracks`, {
    headers: BEARER,
    body: JSON.stringify({ uris: ["spotify:track:trk-mon-2"] }),
  });
  assert.equal(appended.status, 201);

  const evidence = call(stub, "GET", "/_stub/playlists");
  assert.equal(evidence.status, 200);
  assert.equal(evidence.json.playlists.length, 1);
  assert.deepEqual(evidence.json.playlists[0].uris, ["spotify:track:trk-mon-2"]);
});

test("protected routes require a bearer token", () => {
  const stub = createStub();
  const response = call(stub, "GET", "/v1/me");
  assert.equal(response.status, 401);
});

test("the HTTP layer serves the same handler over a real socket", async () => {
  const server = createServer({ stub: createStub() });
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  const { port } = server.address();
  try {
    const response = await fetch(`http://127.0.0.1:${port}/health`);
    assert.equal(response.status, 200);
    assert.deepEqual(await response.json(), { status: "ok" });
  } finally {
    await new Promise((resolve) => server.close(resolve));
  }
});
