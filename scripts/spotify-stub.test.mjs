import assert from "node:assert/strict";
import { test } from "node:test";
import {
  createServer,
  createStub,
  DEFAULT_CLIENT_ID,
  DEFAULT_CLIENT_SECRET,
  parseFixtures,
} from "./spotify-stub.mjs";

const AUTH = `Basic ${Buffer.from(`${DEFAULT_CLIENT_ID}:${DEFAULT_CLIENT_SECRET}`).toString("base64")}`;
const BAD_AUTH = `Basic ${Buffer.from(`${DEFAULT_CLIENT_ID}:wrong`).toString("base64")}`;
const BEARER = { authorization: "Bearer dev-access-token" };
const JSON_HEADERS = { ...BEARER, "content-type": "application/json" };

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

test("single track lookup by id returns the fixture track with its album id", () => {
  const stub = createStub();
  const response = call(stub, "GET", "/v1/tracks/trk-ncs-1", { headers: BEARER });
  assert.equal(response.status, 200);
  assert.equal(response.json.id, "trk-ncs-1");
  assert.equal(response.json.external_ids.isrc, "USNC10000001");
  assert.equal(response.json.album.id, "album-ncs-1");

  const missing = call(stub, "GET", "/v1/tracks/missing", { headers: BEARER });
  assert.equal(missing.status, 404);
});

test("search by label returns that label's albums", () => {
  const stub = createStub();
  const response = call(
    stub,
    "GET",
    `/v1/search?q=label%3A%22Monstercat%22&type=album&limit=10&offset=0`,
    { headers: BEARER },
  );
  assert.equal(response.status, 200);
  assert.equal(response.json.albums.total, 2);
  assert.equal(response.json.albums.items.length, 2);
});

test("artist albums page through only the albums credited to that artist", () => {
  const stub = createStub();
  const response = call(
    stub,
    "GET",
    "/v1/artists/artist-monstercat/albums?include_groups=album%2Csingle%2Ccompilation&limit=50&offset=0",
    { headers: BEARER },
  );
  assert.equal(response.status, 200);
  assert.equal(response.json.total, 2);
  assert.equal(response.json.items.length, 2);
  assert.equal(response.json.items[0].artists[0].id, "artist-monstercat");

  const paged = call(stub, "GET", "/v1/artists/artist-monstercat/albums?limit=50&offset=1", {
    headers: BEARER,
  });
  assert.equal(paged.json.items.length, 1);

  const ncs = call(stub, "GET", "/v1/artists/artist-ncs/albums", { headers: BEARER });
  assert.equal(ncs.status, 200);
  assert.equal(ncs.json.total, 2);
  assert.ok(ncs.json.items.every((album) => album.id.startsWith("album-ncs-")));
});

test("the fixture catalog adds Fixture Label with a known and an unknown release", () => {
  const stub = createStub();
  const fixture = call(
    stub,
    "GET",
    `/v1/search?q=label%3A%22Fixture%20Label%22&type=album&limit=10&offset=0`,
    { headers: BEARER },
  );
  assert.equal(fixture.status, 200);
  assert.equal(fixture.json.albums.total, 2);
  assert.deepEqual(
    fixture.json.albums.items.map((album) => album.id).sort(),
    ["album-fixture-1", "album-fixture-2"],
  );
  assert.deepEqual(
    fixture.json.albums.items
      .flatMap((album) => album.tracks.items.map((track) => track.external_ids.isrc))
      .sort(),
    ["USFIX2300001", "USFIX2300002"],
  );

  const vault = call(
    stub,
    "GET",
    `/v1/search?q=label%3A%22Fixture%20Label%20Vault%22&type=album&limit=10&offset=0`,
    { headers: BEARER },
  );
  assert.equal(vault.status, 200);
  assert.equal(vault.json.albums.total, 1);
  assert.equal(vault.json.albums.items[0].id, "album-fixture-3");

  const vaultArtist = call(stub, "GET", "/v1/artists/artist-fixture-vault/albums", {
    headers: BEARER,
  });
  assert.equal(vaultArtist.json.total, 1);
  assert.equal(vaultArtist.json.items[0].id, "album-fixture-3");
});

test("artist albums reject a limit above 50", () => {
  const stub = createStub();
  const response = call(stub, "GET", "/v1/artists/artist-fixture/albums?limit=51", {
    headers: BEARER,
  });
  assert.equal(response.status, 400);
});

test("albums by id include tracks and copyrights, tracks by id include the isrc", () => {
  const stub = createStub();
  const albums = call(stub, "GET", "/v1/albums?ids=album-mon-1,album-mon-2", { headers: BEARER });
  assert.equal(albums.status, 200);
  assert.equal(albums.json.albums.length, 2);
  const first = albums.json.albums[0];
  assert.equal(first.label, "Monstercat");
  assert.equal(first.copyrights[0].text, "2023 Monstercat");
  assert.equal(first.copyrights[0].type, "P");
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
  const created = call(stub, "POST", "/v1/me/playlists", {
    headers: JSON_HEADERS,
    body: JSON.stringify({ name: "acceptance" }),
  });
  assert.equal(created.status, 201);
  const playlistId = created.json.id;

  const appended = call(stub, "POST", `/v1/playlists/${playlistId}/items`, {
    headers: JSON_HEADERS,
    body: JSON.stringify({ uris: ["spotify:track:trk-mon-2"] }),
  });
  assert.equal(appended.status, 201);

  const evidence = call(stub, "GET", "/_stub/playlists");
  assert.equal(evidence.status, 200);
  assert.equal(evidence.json.playlists.length, 1);
  assert.deepEqual(evidence.json.playlists[0].uris, ["spotify:track:trk-mon-2"]);
});

test("API errors use Spotify's error envelope and token errors stay RFC 6749", () => {
  const stub = createStub();

  const unauthorized = call(stub, "GET", "/v1/me");
  assert.equal(unauthorized.status, 401);
  assert.equal(unauthorized.json.error.status, 401);
  assert.equal(typeof unauthorized.json.error.message, "string");

  const notFound = call(stub, "GET", "/v1/albums/album-unknown", { headers: BEARER });
  assert.equal(notFound.status, 404);
  assert.equal(notFound.json.error.status, 404);
  assert.equal(typeof notFound.json.error.message, "string");

  const badClient = token(stub, { grant_type: "client_credentials" }, BAD_AUTH);
  assert.equal(badClient.status, 401);
  assert.equal(badClient.json.error, "invalid_client");
  assert.equal(typeof badClient.json.error_description, "string");

  const missingCode = token(stub, { grant_type: "authorization_code" });
  assert.equal(missingCode.status, 400);
  assert.equal(missingCode.json.error, "invalid_request");
});

test("writes require an application/json Content-Type", () => {
  const stub = createStub();

  const missing = call(stub, "POST", "/v1/me/playlists", {
    headers: BEARER,
    body: JSON.stringify({ name: "acceptance" }),
  });
  assert.equal(missing.status, 400);
  assert.equal(missing.json.error.status, 400);

  const wrong = call(stub, "POST", "/v1/me/playlists", {
    headers: { ...BEARER, "content-type": "text/plain" },
    body: JSON.stringify({ name: "acceptance" }),
  });
  assert.equal(wrong.status, 400);

  const created = call(stub, "POST", "/v1/me/playlists", {
    headers: { ...BEARER, "content-type": "application/json; charset=utf-8" },
    body: JSON.stringify({ name: "acceptance" }),
  });
  assert.equal(created.status, 201);
  const playlistId = created.json.id;

  const addWithoutContentType = call(stub, "POST", `/v1/playlists/${playlistId}/items`, {
    headers: BEARER,
    body: JSON.stringify({ uris: ["spotify:track:trk-mon-1"] }),
  });
  assert.equal(addWithoutContentType.status, 400);
  assert.deepEqual(stub.playlists[0].uris, []);
});

test("search enforces the limit and offset caps and pages results", () => {
  const stub = createStub();

  const zeroLimit = call(stub, "GET", "/v1/search?q=isrc%3AUSNC10000001&type=track&limit=0", {
    headers: BEARER,
  });
  assert.equal(zeroLimit.status, 400);
  assert.equal(zeroLimit.json.error.status, 400);

  const highLimit = call(stub, "GET", "/v1/search?q=isrc%3AUSNC10000001&type=track&limit=11", {
    headers: BEARER,
  });
  assert.equal(highLimit.status, 400);

  const tooDeep = call(
    stub,
    "GET",
    "/v1/search?q=label%3A%22Monstercat%22&type=album&limit=10&offset=991",
    { headers: BEARER },
  );
  assert.equal(tooDeep.status, 400);

  const atCap = call(
    stub,
    "GET",
    "/v1/search?q=label%3A%22Monstercat%22&type=album&limit=10&offset=990",
    { headers: BEARER },
  );
  assert.equal(atCap.status, 200);

  const page = call(
    stub,
    "GET",
    "/v1/search?q=label%3A%22Monstercat%22&type=album&limit=1&offset=1",
    { headers: BEARER },
  );
  assert.equal(page.status, 200);
  assert.equal(page.json.albums.total, 2);
  assert.equal(page.json.albums.items.length, 1);
  assert.equal(page.json.albums.items[0].id, "album-mon-2");
});

test("bulk album and track lookups enforce their id caps", () => {
  const stub = createStub();
  const manyAlbums = Array.from({ length: 21 }, (_, index) => `album-${index}`).join(",");
  const twentyAlbums = Array.from({ length: 20 }, (_, index) => `album-${index}`).join(",");
  const manyTracks = Array.from({ length: 101 }, (_, index) => `trk-${index}`).join(",");
  const hundredTracks = Array.from({ length: 100 }, (_, index) => `trk-${index}`).join(",");

  assert.equal(call(stub, "GET", `/v1/albums?ids=${manyAlbums}`, { headers: BEARER }).status, 400);
  assert.equal(call(stub, "GET", `/v1/albums?ids=${twentyAlbums}`, { headers: BEARER }).status, 200);
  assert.equal(call(stub, "GET", `/v1/tracks?ids=${manyTracks}`, { headers: BEARER }).status, 400);
  assert.equal(call(stub, "GET", `/v1/tracks?ids=${hundredTracks}`, { headers: BEARER }).status, 200);
  assert.equal(call(stub, "GET", "/v1/albums", { headers: BEARER }).status, 400);
  assert.equal(call(stub, "GET", "/v1/tracks", { headers: BEARER }).status, 400);
});

test("bulk lookups keep null slots for unknown ids", () => {
  const stub = createStub();

  const albums = call(stub, "GET", "/v1/albums?ids=album-mon-1,album-unknown,album-ncs-1", {
    headers: BEARER,
  });
  assert.equal(albums.status, 200);
  assert.equal(albums.json.albums.length, 3);
  assert.equal(albums.json.albums[0].id, "album-mon-1");
  assert.equal(albums.json.albums[1], null);
  assert.equal(albums.json.albums[2].id, "album-ncs-1");

  const tracks = call(stub, "GET", "/v1/tracks?ids=trk-mon-1,trk-unknown,trk-ncs-1", {
    headers: BEARER,
  });
  assert.equal(tracks.status, 200);
  assert.equal(tracks.json.tracks.length, 3);
  assert.equal(tracks.json.tracks[0].id, "trk-mon-1");
  assert.equal(tracks.json.tracks[1], null);
  assert.equal(tracks.json.tracks[2].id, "trk-ncs-1");
});

test("a track embeds a simplified album while the album route stays full", () => {
  const stub = createStub();
  const response = call(stub, "GET", "/v1/search?q=isrc%3AUSNC10000001&type=track", {
    headers: BEARER,
  });
  const [track] = response.json.tracks.items;
  assert.equal(track.album.id, "album-ncs-1");
  assert.equal(track.album.name, "NCS Releases Vol. 1");
  assert.equal(track.album.release_date, "2023-05-01");
  assert.equal(track.album.label, undefined);
  assert.equal(track.album.copyrights, undefined);
  assert.equal(track.album.tracks, undefined);

  const full = call(stub, "GET", "/v1/albums/album-ncs-1", { headers: BEARER });
  assert.equal(full.status, 200);
  assert.equal(full.json.label, "NCS");
  assert.equal(full.json.tracks.items.length, 1);
  assert.ok(full.json.copyrights.length > 0);
});

test("playlist metadata lookup resolves fixture and created playlists with names and counts", () => {
  const stub = createStub();

  const fixture = call(stub, "GET", "/v1/playlists/4pX2kL9sQe7mN1vT8wYb3C", {
    headers: BEARER,
  });
  assert.equal(fixture.status, 200);
  assert.equal(fixture.json.id, "4pX2kL9sQe7mN1vT8wYb3C");
  assert.equal(fixture.json.name, "pick");
  assert.equal(fixture.json.tracks.total, 132);

  const missing = call(stub, "GET", "/v1/playlists/unknown-playlist", { headers: BEARER });
  assert.equal(missing.status, 404);
  assert.equal(missing.json.error.status, 404);

  const created = call(stub, "POST", "/v1/me/playlists", {
    headers: JSON_HEADERS,
    body: JSON.stringify({ name: "acceptance" }),
  });
  const createdMetadata = call(stub, "GET", `/v1/playlists/${created.json.id}`, {
    headers: BEARER,
  });
  assert.equal(createdMetadata.status, 200);
  assert.equal(createdMetadata.json.name, "acceptance");
  assert.equal(createdMetadata.json.tracks.total, 0);
});

test("the authorization grant requests the playlist read scopes", () => {
  const stub = createStub();
  const exchanged = token(stub, {
    grant_type: "authorization_code",
    code: "dev-authorization-code",
    redirect_uri: "http://127.0.0.1:8121/callback",
  });
  const scopes = exchanged.json.scope.split(" ");
  assert.ok(scopes.includes("playlist-read-private"));
  assert.ok(scopes.includes("playlist-read-collaborative"));
});

test("the current playlist routes create, add items and read them back", () => {
  const stub = createStub();
  const created = call(stub, "POST", "/v1/me/playlists", {
    headers: JSON_HEADERS,
    body: JSON.stringify({ name: "acceptance" }),
  });
  assert.equal(created.status, 201);
  const playlistId = created.json.id;

  const added = call(stub, "POST", `/v1/playlists/${playlistId}/items`, {
    headers: JSON_HEADERS,
    body: JSON.stringify({
      uris: ["spotify:track:trk-mon-1", "spotify:track:trk-ncs-2"],
    }),
  });
  assert.equal(added.status, 201);

  const items = call(stub, "GET", `/v1/playlists/${playlistId}/items`, { headers: BEARER });
  assert.equal(items.status, 200);
  assert.equal(items.json.total, 2);
  assert.equal(items.json.items.length, 2);
  assert.equal(items.json.items[0].track.id, "trk-mon-1");
  assert.equal(items.json.items[0].track.uri, "spotify:track:trk-mon-1");
  assert.equal(items.json.items[1].track.id, "trk-ncs-2");

  const evidence = call(stub, "GET", "/_stub/playlists");
  assert.deepEqual(evidence.json.playlists[0].uris, [
    "spotify:track:trk-mon-1",
    "spotify:track:trk-ncs-2",
  ]);

  const missingPlaylist = call(stub, "GET", "/v1/playlists/acceptance-playlist-999/items", {
    headers: BEARER,
  });
  assert.equal(missingPlaylist.status, 404);
  assert.equal(missingPlaylist.json.error.status, 404);
});

test("quota 429 speaks the error envelope with QUOTA_EXCEEDED", () => {
  const stub = createStub({
    fixtures: [{ fixture: "quota-exceeded", operation: "search" }],
  });

  const quota = call(stub, "GET", "/v1/search?q=isrc%3AUSNC10000001&type=track", {
    headers: BEARER,
  });
  assert.equal(quota.status, 429);
  assert.equal(quota.json.error.status, 429);
  assert.equal(quota.json.error.reason, "QUOTA_EXCEEDED");
  assert.equal(typeof quota.json.error.message, "string");

  const next = call(stub, "GET", "/v1/search?q=isrc%3AUSNC10000001&type=track", {
    headers: BEARER,
  });
  assert.equal(next.status, 200);
});

test("refresh-invalid-grant can target a specific exchanged refresh token", () => {
  const stub = createStub({
    fixtures: [
      { fixture: "refresh-invalid-grant", refreshToken: "dev-refresh-token-1" },
      { fixture: "refresh-invalid-grant", refreshToken: "dev-refresh-token-3" },
    ],
  });
  const exchange = () =>
    token(stub, {
      grant_type: "authorization_code",
      code: "dev-authorization-code",
      redirect_uri: "http://127.0.0.1:8121/callback",
    });
  const refresh = (refreshToken) =>
    token(stub, { grant_type: "refresh_token", refresh_token: refreshToken });

  const first = exchange();
  assert.equal(first.status, 200);
  assert.equal(first.json.refresh_token, "dev-refresh-token-1");
  assert.ok(first.json.expires_in < 60);
  const rejected = refresh(first.json.refresh_token);
  assert.equal(rejected.status, 400);
  assert.deepEqual(rejected.json, { error: "invalid_grant" });

  const second = exchange();
  assert.equal(second.status, 200);
  assert.equal(second.json.refresh_token, "dev-refresh-token-2");
  assert.equal(second.json.expires_in, 3600);
  const unrelated = refresh(second.json.refresh_token);
  assert.equal(unrelated.status, 200);
  assert.ok(unrelated.json.access_token);

  const third = exchange();
  assert.equal(third.status, 200);
  assert.equal(third.json.refresh_token, "dev-refresh-token-3");
  assert.ok(third.json.expires_in < 60);
  const revoked = refresh(third.json.refresh_token);
  assert.equal(revoked.status, 400);
  assert.deepEqual(revoked.json, { error: "invalid_grant" });

  const fourth = exchange();
  assert.equal(fourth.status, 200);
  assert.equal(fourth.json.refresh_token, "dev-refresh-token-4");
  assert.equal(fourth.json.expires_in, 3600);
  assert.equal(refresh(fourth.json.refresh_token).status, 200);
});

test("refresh-invalid-grant shortens the exchanged token and fails refreshes in order", () => {
  const stub = createStub({
    fixtures: [{ fixture: "refresh-invalid-grant", count: 2 }],
  });

  const exchanged = token(stub, {
    grant_type: "authorization_code",
    code: "dev-authorization-code",
    redirect_uri: "http://127.0.0.1:8121/callback",
  });
  assert.equal(exchanged.status, 200);
  assert.ok(exchanged.json.expires_in < 60);

  const firstRefresh = token(stub, {
    grant_type: "refresh_token",
    refresh_token: exchanged.json.refresh_token,
  });
  assert.equal(firstRefresh.status, 400);
  assert.deepEqual(firstRefresh.json, { error: "invalid_grant" });

  const secondRefresh = token(stub, {
    grant_type: "refresh_token",
    refresh_token: exchanged.json.refresh_token,
  });
  assert.equal(secondRefresh.status, 400);
  assert.deepEqual(secondRefresh.json, { error: "invalid_grant" });

  const thirdRefresh = token(stub, {
    grant_type: "refresh_token",
    refresh_token: exchanged.json.refresh_token,
  });
  assert.equal(thirdRefresh.status, 200);
  assert.ok(thirdRefresh.json.access_token);

  const laterExchange = token(stub, {
    grant_type: "authorization_code",
    code: "dev-authorization-code",
    redirect_uri: "http://127.0.0.1:8121/callback",
  });
  assert.equal(laterExchange.status, 200);
  assert.equal(laterExchange.json.expires_in, 3600);
});

test("playlist-add-fail fails only the designated label, in order, without retry-after", () => {
  const stub = createStub({
    fixtures: [{ fixture: "playlist-add-fail", label: "NCS", count: 2 }],
  });
  const ncs = call(stub, "POST", "/v1/me/playlists", {
    headers: JSON_HEADERS,
    body: JSON.stringify({ name: "2026-NCS Releases" }),
  }).json.id;
  const monstercat = call(stub, "POST", "/v1/me/playlists", {
    headers: JSON_HEADERS,
    body: JSON.stringify({ name: "2026-Monstercat" }),
  }).json.id;

  const otherLabel = call(stub, "POST", `/v1/playlists/${monstercat}/items`, {
    headers: JSON_HEADERS,
    body: JSON.stringify({ uris: ["spotify:track:trk-mon-1"] }),
  });
  assert.equal(otherLabel.status, 201);

  const deceptive = call(stub, "POST", "/v1/me/playlists", {
    headers: JSON_HEADERS,
    body: JSON.stringify({ name: "NCS mix" }),
  }).json.id;
  const nonMatchingTrack = call(stub, "POST", `/v1/playlists/${deceptive}/items`, {
    headers: JSON_HEADERS,
    body: JSON.stringify({ uris: ["spotify:track:trk-mon-1"] }),
  });
  assert.equal(nonMatchingTrack.status, 201);

  const failedOnce = call(stub, "POST", `/v1/playlists/${ncs}/items`, {
    headers: JSON_HEADERS,
    body: JSON.stringify({ uris: ["spotify:track:trk-ncs-1"] }),
  });
  assert.equal(failedOnce.status, 500);
  assert.equal(failedOnce.json.error.status, 500);
  assert.equal(failedOnce.headers["retry-after"], undefined);
  assert.equal(failedOnce.headers["Retry-After"], undefined);
  assert.deepEqual(stub.playlists.find((playlist) => playlist.id === ncs).uris, []);

  const failedTwice = call(stub, "POST", `/v1/playlists/${ncs}/items`, {
    headers: JSON_HEADERS,
    body: JSON.stringify({ uris: ["spotify:track:trk-ncs-1"] }),
  });
  assert.equal(failedTwice.status, 500);

  const succeeded = call(stub, "POST", `/v1/playlists/${ncs}/items`, {
    headers: JSON_HEADERS,
    body: JSON.stringify({ uris: ["spotify:track:trk-ncs-1"] }),
  });
  assert.equal(succeeded.status, 201);
  assert.deepEqual(stub.playlists.find((playlist) => playlist.id === ncs).uris, [
    "spotify:track:trk-ncs-1",
  ]);
});

test("playlist-add-hold delays the designated label add once and then releases it", () => {
  const stub = createStub({
    fixtures: [{ fixture: "playlist-add-hold", label: "NCS", holdMs: 50 }],
  });
  const ncs = call(stub, "POST", "/v1/me/playlists", {
    headers: JSON_HEADERS,
    body: JSON.stringify({ name: "NCS" }),
  }).json.id;

  const held = call(stub, "POST", `/v1/playlists/${ncs}/items`, {
    headers: JSON_HEADERS,
    body: JSON.stringify({ uris: ["spotify:track:trk-ncs-1"] }),
  });
  assert.equal(held.status, 201);
  assert.equal(held.delayMs, 50);
  assert.deepEqual(stub.playlists.find((playlist) => playlist.id === ncs).uris, [
    "spotify:track:trk-ncs-1",
  ]);

  const released = call(stub, "POST", `/v1/playlists/${ncs}/items`, {
    headers: JSON_HEADERS,
    body: JSON.stringify({ uris: ["spotify:track:trk-ncs-2"] }),
  });
  assert.equal(released.status, 201);
  assert.equal(released.delayMs, undefined);
});

test("the HTTP layer holds a playlist-add response for the fixture window", async () => {
  const stub = createStub({
    fixtures: [{ fixture: "playlist-add-hold", label: "NCS", holdMs: 120 }],
  });
  const server = createServer({ stub });
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  const { port } = server.address();
  const base = `http://127.0.0.1:${port}`;
  try {
    const created = await fetch(`${base}/v1/me/playlists`, {
      method: "POST",
      headers: JSON_HEADERS,
      body: JSON.stringify({ name: "NCS" }),
    });
    const playlistId = (await created.json()).id;

    const started = Date.now();
    const first = fetch(`${base}/v1/playlists/${playlistId}/items`, {
      method: "POST",
      headers: JSON_HEADERS,
      body: JSON.stringify({ uris: ["spotify:track:trk-ncs-1"] }),
    });
    await new Promise((resolve) => setTimeout(resolve, 20));
    const second = fetch(`${base}/v1/playlists/${playlistId}/items`, {
      method: "POST",
      headers: JSON_HEADERS,
      body: JSON.stringify({ uris: ["spotify:track:trk-ncs-2"] }),
    });

    const secondResponse = await second;
    assert.equal(secondResponse.status, 201);
    const secondElapsed = Date.now() - started;
    const firstResponse = await first;
    assert.equal(firstResponse.status, 201);
    const firstElapsed = Date.now() - started;

    assert.ok(secondElapsed < 100, `second add took ${secondElapsed}ms`);
    assert.ok(firstElapsed >= 110, `held add took only ${firstElapsed}ms`);
  } finally {
    await new Promise((resolve) => server.close(resolve));
  }
});

test("playlist-gone faults the designated label playlist add once and then allows it", () => {
  const stub = createStub({
    fixtures: [{ fixture: "playlist-gone", label: "Fixture Label", track: "USARC2300001" }],
  });
  const playlist = call(stub, "POST", "/v1/me/playlists", {
    headers: JSON_HEADERS,
    body: JSON.stringify({ name: "Fixture Label" }),
  }).json.id;

  const other = call(stub, "POST", `/v1/playlists/${playlist}/items`, {
    headers: JSON_HEADERS,
    body: JSON.stringify({ uris: ["spotify:track:trk-fixture-1"] }),
  });
  assert.equal(other.status, 201);

  const gone = call(stub, "POST", `/v1/playlists/${playlist}/items`, {
    headers: JSON_HEADERS,
    body: JSON.stringify({ uris: ["spotify:track:trk-arcane-1"] }),
  });
  assert.equal(gone.status, 404);
  assert.equal(gone.json.error.status, 404);
  assert.deepEqual(
    stub.playlists.find((candidate) => candidate.id === playlist).uris,
    ["spotify:track:trk-fixture-1"],
  );

  const recreated = call(stub, "POST", "/v1/me/playlists", {
    headers: JSON_HEADERS,
    body: JSON.stringify({ name: "Fixture Label" }),
  }).json.id;
  const retry = call(stub, "POST", `/v1/playlists/${recreated}/items`, {
    headers: JSON_HEADERS,
    body: JSON.stringify({ uris: ["spotify:track:trk-arcane-1"] }),
  });
  assert.equal(retry.status, 201);
});

test("playlist-gone matches the label playlist name, not another label's playlist", () => {
  const stub = createStub({
    fixtures: [{ fixture: "playlist-gone", label: "Fixture Label" }],
  });
  const other = call(stub, "POST", "/v1/me/playlists", {
    headers: JSON_HEADERS,
    body: JSON.stringify({ name: "Monstercat" }),
  }).json.id;
  const unaffected = call(stub, "POST", `/v1/playlists/${other}/items`, {
    headers: JSON_HEADERS,
    body: JSON.stringify({ uris: ["spotify:track:trk-mon-1"] }),
  });
  assert.equal(unaffected.status, 201);

  const fixture = call(stub, "POST", "/v1/me/playlists", {
    headers: JSON_HEADERS,
    body: JSON.stringify({ name: "Fixture Label" }),
  }).json.id;
  const gone = call(stub, "POST", `/v1/playlists/${fixture}/items`, {
    headers: JSON_HEADERS,
    body: JSON.stringify({ uris: ["spotify:track:trk-arcane-1"] }),
  });
  assert.equal(gone.status, 404);
});

test("playlist-gone accepts a track target only on its own fixture", () => {
  assert.throws(
    () => createStub({ fixtures: [{ fixture: "playlist-gone", track: "" }] }),
    /track/i,
  );
  assert.throws(
    () =>
      createStub({
        fixtures: [{ fixture: "playlist-add-fail", track: "USARC2300001" }],
      }),
    /track/i,
  );
  assert.ok(
    createStub({
      fixtures: [{ fixture: "playlist-gone", label: "Fixture Label", track: "USARC2300001" }],
    }),
  );
});

test("the fixture catalog adds the Arcane Music and Fixture Label Encore releases", () => {
  const stub = createStub();

  const arcane = call(
    stub,
    "GET",
    `/v1/search?q=label%3A%22Arcane%20Music%22&type=album&limit=10&offset=0`,
    { headers: BEARER },
  );
  assert.equal(arcane.status, 200);
  assert.equal(arcane.json.albums.total, 1);
  assert.equal(arcane.json.albums.items[0].id, "album-arcane-1");

  const arcaneAlbum = call(stub, "GET", "/v1/albums/album-arcane-1", { headers: BEARER });
  assert.equal(arcaneAlbum.status, 200);
  assert.equal(arcaneAlbum.json.label, "Arcane Music");
  assert.equal(arcaneAlbum.json.tracks.items[0].external_ids.isrc, "USARC2300001");
  assert.equal(arcaneAlbum.json.tracks.items[0].name, "Arcane Track");

  const encore = call(
    stub,
    "GET",
    `/v1/search?q=label%3A%22Fixture%20Label%20Encore%22&type=album&limit=10&offset=0`,
    { headers: BEARER },
  );
  assert.equal(encore.status, 200);
  assert.equal(encore.json.albums.total, 1);
  assert.equal(encore.json.albums.items[0].id, "album-fixture-4");

  const encoreAlbum = call(stub, "GET", "/v1/albums/album-fixture-4", { headers: BEARER });
  assert.equal(encoreAlbum.json.tracks.items[0].external_ids.isrc, "USFIX2300004");
});

test("fixtures are parsed from startup JSON and reject unknown names", () => {
  assert.deepEqual(parseFixtures(""), []);
  const parsed = parseFixtures(JSON.stringify([{ fixture: "refresh-invalid-grant", count: 2 }]));
  assert.equal(parsed[0].fixture, "refresh-invalid-grant");
  assert.throws(() => createStub({ fixtures: [{ fixture: "not-a-fixture" }] }), /fixture/i);
  assert.throws(
    () =>
      createStub({
        fixtures: [{ fixture: "refresh-invalid-grant", refreshToken: "" }],
      }),
    /refresh token/i,
  );
  assert.throws(
    () =>
      createStub({
        fixtures: [{ fixture: "playlist-add-fail", refreshToken: "dev-refresh-token-1" }],
      }),
    /refresh token/i,
  );
});

test("protected routes require a bearer token", () => {
  const stub = createStub();
  const response = call(stub, "GET", "/v1/me");
  assert.equal(response.status, 401);
});

test("the HTTP server keeps idle connections alive across the acceptance gap", () => {
  const server = createServer({ stub: createStub() });
  assert.ok(server.keepAliveTimeout >= 120000, `keepAliveTimeout is ${server.keepAliveTimeout}`);
  assert.ok(server.headersTimeout > server.keepAliveTimeout);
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

test("configured fixture playlists expose seeded items and support removing them", () => {
  const stub = createStub();
  const sourceId = "4pX2kL9sQe7mN1vT8wYb3C";
  const items = call(stub, "GET", `/v1/playlists/${sourceId}/items`, { headers: BEARER });
  assert.equal(items.status, 200);
  assert.deepEqual(
    items.json.items.map((item) => item.track.id),
    ["fixture-soundeo", "fixture-outside", "fixture-unresolved"],
  );
  assert.equal(items.json.items[0].track.name, "One Night");
  assert.deepEqual(items.json.items[0].track.artists, [{ name: "Technogen" }]);
  assert.equal(items.json.items[2].track.name, "Broken Lookup");
  assert.deepEqual(items.json.items[2].track.artists, [{ name: "Broken Artist" }]);

  const removed = call(stub, "DELETE", `/v1/playlists/${sourceId}/items`, {
    headers: JSON_HEADERS,
    body: JSON.stringify({ items: [{ uri: "spotify:track:fixture-soundeo" }] }),
  });
  assert.equal(removed.status, 200);
  const after = call(stub, "GET", `/v1/playlists/${sourceId}/items`, { headers: BEARER });
  assert.deepEqual(
    after.json.items.map((item) => item.track.id),
    ["fixture-outside", "fixture-unresolved"],
  );
});
