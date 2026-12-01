// In-repo Spotify stub for offline acceptance (docs/runbooks/acceptance.md).
//
// It answers the subset of accounts.spotify.com and api.spotify.com the backend uses, so the
// explorer/introspect and consolidate journeys run with no real Spotify app, account or network:
//
//   POST /api/token          client_credentials, authorization_code and refresh_token grants
//   GET  /authorize          the browser consent screen — redirects straight back with a code
//   GET  /v1/me              the connected (fixture) user
//   GET  /v1/search          isrc: track lookup and label: album lookup
//   GET  /v1/albums[/{id}]   album lookups (single and ?ids=)
//   GET  /v1/tracks          track lookups by ?ids=
//   POST /v1/users/{id}/playlists and /v1/playlists/{id}/tracks
//   GET  /_stub/playlists    the playlists built this run, for acceptance evidence
//
// The single fixture credential pair is the dev-only secret the acceptance runbook injects as
// SPOTIFY_CLIENT_SECRET — it only ever works against this stub. Point the API at it with
// SPOTIFY_AUTH_URI / SPOTIFY_API_URI and the SPA at it with VITE_SPOTIFY_AUTHORIZE_URL.
//
// Zero dependencies. Run with: SPOTIFY_STUB_PORT=8124 node scripts/spotify-stub.mjs

import { createServer as createHttpServer } from "node:http";
import { pathToFileURL } from "node:url";

export const DEFAULT_PORT = 8124;
export const DEFAULT_CLIENT_ID = "5a5af3ea4d104213872ebff79136fcda";
export const DEFAULT_CLIENT_SECRET = "dev-spotify-client-secret";
export const DEV_USER_ID = "dev-user";
export const AUTHORIZATION_CODE = "dev-authorization-code";
export const SCOPE = "playlist-modify-public playlist-modify-private";

const DEFAULT_CATALOG = [
  {
    name: "Monstercat",
    albums: [
      {
        id: "album-mon-1",
        name: "Monstercat Instinct Vol. 1",
        release_date: "2023-06-01",
        tracks: [{ id: "trk-mon-1", name: "Monstercat Instinct One", isrc: "CAMON2300001" }],
      },
      {
        id: "album-mon-2",
        name: "Monstercat Uncaged Vol. 1",
        release_date: "2023-07-15",
        tracks: [{ id: "trk-mon-2", name: "Monstercat Uncaged Two", isrc: "CAMON2300002" }],
      },
    ],
  },
  {
    name: "NCS",
    albums: [
      {
        id: "album-ncs-1",
        name: "NCS Releases Vol. 1",
        release_date: "2023-05-01",
        tracks: [{ id: "trk-ncs-1", name: "NCS Track One", isrc: "USNC10000001" }],
      },
      {
        id: "album-ncs-2",
        name: "NCS Releases Vol. 2",
        release_date: "2023-08-20",
        tracks: [{ id: "trk-ncs-2", name: "NCS Track Two", isrc: "USNC10000002" }],
      },
    ],
  },
];

function normalizeCatalog(catalog) {
  const labels = catalog.map((label) => ({
    name: label.name,
    albums: label.albums.map((album) => ({
      id: album.id,
      name: album.name,
      release_date: album.release_date,
      // The backend strips "records"/"recordings" from the album label and the year from each
      // copyright, so the fixture is already in the shape that cleaning produces.
      label: label.name,
      copyrights: [{ text: `${album.release_date.slice(0, 4)} ${label.name}` }],
      tracks: album.tracks.map((track) => ({
        id: track.id,
        name: track.name,
        isrc: track.isrc,
        albumId: album.id,
      })),
    })),
  }));

  const tracksById = new Map();
  const trackByIsrc = new Map();
  for (const label of labels) {
    for (const album of label.albums) {
      for (const track of album.tracks) {
        tracksById.set(track.id, track);
        trackByIsrc.set(track.isrc.toUpperCase(), track);
      }
    }
  }

  return { labels, tracksById, trackByIsrc };
}

function header(headers, name) {
  return headers?.[name] ?? headers?.[name.toLowerCase()] ?? headers?.[name.toUpperCase()];
}

function isBasicAuthorized(headers, clientId, clientSecret) {
  const value = header(headers, "authorization") ?? "";
  const match = /^Basic\s+(.+)$/i.exec(value);
  if (!match) return false;
  const decoded = Buffer.from(match[1], "base64").toString("utf8");
  return decoded === `${clientId}:${clientSecret}`;
}

function isBearerAuthorized(headers) {
  const value = header(headers, "authorization") ?? "";
  return /^Bearer\s+\S+/i.test(value);
}

function json(status, payload) {
  return {
    status,
    headers: { "content-type": "application/json" },
    body: JSON.stringify(payload),
  };
}

function albumHeader(album) {
  return {
    id: album.id,
    name: album.name,
    release_date: album.release_date,
    label: album.label,
    copyrights: album.copyrights,
  };
}

function albumSummary(album) {
  return { ...albumHeader(album), tracks: { items: [], total: 0 } };
}

function trackJson(track, album) {
  return {
    id: track.id,
    name: track.name,
    artists: [{ name: "Fixture Artist" }],
    album: albumSummary(album),
    external_ids: { isrc: track.isrc },
  };
}

function albumJson(album) {
  return {
    ...albumHeader(album),
    tracks: {
      items: album.tracks.map((track) => trackJson(track, album)),
      total: album.tracks.length,
    },
  };
}

function findAlbum(catalog, id) {
  for (const label of catalog.labels) {
    const album = label.albums.find((candidate) => candidate.id === id);
    if (album) return album;
  }
  return null;
}

function findLabel(catalog, name) {
  const wanted = name.trim().toLowerCase();
  return catalog.labels.find((label) => label.name.toLowerCase() === wanted) ?? null;
}

export function createStub({
  clientId = DEFAULT_CLIENT_ID,
  clientSecret = DEFAULT_CLIENT_SECRET,
  catalog = DEFAULT_CATALOG,
} = {}) {
  const data = normalizeCatalog(catalog);
  const playlists = [];
  let playlistSequence = 0;

  function handleToken({ headers, body }) {
    if (!isBasicAuthorized(headers, clientId, clientSecret)) {
      return json(401, { error: "invalid_client", error_description: "bad client credentials" });
    }

    const form = new URLSearchParams(body);
    const grantType = form.get("grant_type");
    if (grantType === "client_credentials") {
      return json(200, {
        access_token: "dev-client-access-token",
        token_type: "Bearer",
        expires_in: 3600,
      });
    }
    if (grantType === "authorization_code") {
      if (!form.get("code")) {
        return json(400, { error: "invalid_request", error_description: "missing code" });
      }
      return json(200, {
        access_token: "dev-user-access-token",
        token_type: "Bearer",
        scope: SCOPE,
        expires_in: 3600,
        refresh_token: "dev-refresh-token",
      });
    }
    if (grantType === "refresh_token") {
      if (!form.get("refresh_token")) {
        return json(400, { error: "invalid_request", error_description: "missing refresh_token" });
      }
      return json(200, {
        access_token: "dev-refreshed-access-token",
        token_type: "Bearer",
        scope: SCOPE,
        expires_in: 3600,
      });
    }
    return json(400, { error: "unsupported_grant_type" });
  }

  function handleAuthorize({ searchParams }) {
    const redirectUri = searchParams.get("redirect_uri");
    if (!redirectUri) {
      return json(400, { error: "invalid_request", error_description: "missing redirect_uri" });
    }

    const target = new URL(redirectUri);
    target.searchParams.set("code", AUTHORIZATION_CODE);
    const state = searchParams.get("state");
    if (state) target.searchParams.set("state", state);

    return { status: 302, headers: { location: target.toString() }, body: "" };
  }

  function handleSearch({ searchParams }) {
    const query = searchParams.get("q") ?? "";
    const type = searchParams.get("type");

    if (type === "track") {
      const isrc = query.replace(/^\s*isrc:/i, "").replaceAll('"', "").trim().toUpperCase();
      const track = data.trackByIsrc.get(isrc);
      const album = track ? findAlbum(data, track.albumId) : null;
      return json(200, {
        tracks: {
          items: track && album ? [trackJson(track, album)] : [],
          limit: 20,
          offset: 0,
          total: track ? 1 : 0,
        },
        albums: { items: [], limit: 20, offset: 0, total: 0 },
      });
    }

    if (type === "album") {
      const match = /label:\s*"?([^"]+)"?/i.exec(query);
      const label = match ? findLabel(data, match[1]) : null;
      const albums = label ? label.albums.map((album) => albumJson(album)) : [];
      return json(200, {
        albums: { items: albums, limit: 50, offset: 0, total: albums.length },
        tracks: { items: [], limit: 20, offset: 0, total: 0 },
      });
    }

    return json(400, { error: "invalid_request", error_description: "unsupported search type" });
  }

  function handleAlbums({ pathname, searchParams }) {
    if (pathname === "/v1/albums") {
      const ids = (searchParams.get("ids") ?? "").split(",").filter(Boolean);
      const albums = ids.map((id) => findAlbum(data, id)).filter(Boolean);
      return json(200, { albums: albums.map((album) => albumJson(album)) });
    }

    const id = pathname.slice("/v1/albums/".length);
    const album = findAlbum(data, id);
    if (!album) return json(404, { error: "not_found" });
    return json(200, albumJson(album));
  }

  function handleTracks({ searchParams }) {
    const ids = (searchParams.get("ids") ?? "").split(",").filter(Boolean);
    const tracks = ids
      .map((id) => data.tracksById.get(id))
      .filter(Boolean)
      .map((track) => {
        const album = findAlbum(data, track.albumId);
        return trackJson(track, album);
      });
    return json(200, { tracks });
  }

  function handlePlaylist({ method, pathname, body }) {
    const create = /^\/v1\/users\/[^/]+\/playlists$/.exec(pathname);
    if (create && method === "POST") {
      const payload = body ? JSON.parse(body) : {};
      playlistSequence += 1;
      const playlist = {
        id: `acceptance-playlist-${playlistSequence}`,
        name: payload.name ?? "acceptance playlist",
        uris: [],
      };
      playlists.push(playlist);
      return json(201, { id: playlist.id, name: playlist.name });
    }

    const append = /^\/v1\/playlists\/([^/]+)\/tracks$/.exec(pathname);
    if (append && method === "POST") {
      const playlist = playlists.find((candidate) => candidate.id === append[1]);
      if (!playlist) return json(404, { error: "not_found" });
      const payload = body ? JSON.parse(body) : {};
      playlist.uris.push(...(payload.uris ?? []));
      return json(201, {});
    }

    return null;
  }

  function handle({ method = "GET", url = "/", headers = {}, body = "" }) {
    const { pathname, searchParams } = new URL(url, "http://stub.local");
    method = method.toUpperCase();

    if (pathname === "/health") return json(200, { status: "ok" });

    if (pathname === "/authorize" && method === "GET") {
      return handleAuthorize({ searchParams });
    }

    if (pathname === "/api/token" && method === "POST") {
      return handleToken({ headers, body });
    }

    if (pathname === "/_stub/playlists" && method === "GET") {
      return json(200, { playlists });
    }

    if (!isBearerAuthorized(headers)) {
      return json(401, { error: "invalid_token" });
    }

    if (pathname === "/v1/me" && method === "GET") {
      return json(200, { id: DEV_USER_ID });
    }

    if (pathname === "/v1/search" && method === "GET") {
      return handleSearch({ searchParams });
    }

    if ((pathname === "/v1/albums" || pathname.startsWith("/v1/albums/")) && method === "GET") {
      return handleAlbums({ pathname, searchParams });
    }

    if (pathname === "/v1/tracks" && method === "GET") {
      return handleTracks({ searchParams });
    }

    const playlist = handlePlaylist({ method, pathname, body });
    if (playlist) return playlist;

    return json(404, { error: "not_found" });
  }

  return { handle, playlists };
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
      response.writeHead(result.status, result.headers);
      response.end(result.body);
    });
  });
}

const isMain = process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href;
if (isMain) {
  const host = "127.0.0.1";
  const port = Number(process.env.SPOTIFY_STUB_PORT ?? DEFAULT_PORT);
  createServer().listen(port, host, () => {
    console.log(`spotify-stub listening on http://${host}:${port}`);
  });
}
