// In-repo Spotify stub for offline acceptance (docs/runbooks/acceptance.md).
//
// It answers the subset of accounts.spotify.com and api.spotify.com the backend uses, so the
// follow and consolidate journeys run with no real Spotify app, account or network:
//
//   POST /api/token          client_credentials, authorization_code and refresh_token grants
//   GET  /authorize          the browser consent screen — redirects straight back with a code
//   GET  /v1/me              the connected (fixture) user
//   GET  /v1/search          isrc: track lookup and label: album lookup
//   GET  /v1/albums[/{id}]   album lookups (single and ?ids=)
//   GET  /v1/tracks[/{id}]   track lookups by ?ids= and single id
//   GET  /v1/artists/{id}/albums  Get Artist's Albums, paged
//   POST /v1/me/playlists    create a playlist
//   POST /v1/playlists/{id}/items  add items to a playlist
//   DELETE /v1/playlists/{id}/items  remove items from a playlist
//   GET  /v1/playlists/{id}/items  read a playlist's items
//   GET  /v1/playlists/{id}  read a playlist's name and track count
//   GET  /_stub/playlists    the playlists built this run, for acceptance evidence
//
// Faults are fixture-driven and baked at startup — there is no runtime control endpoint. Set
// SPOTIFY_STUB_FIXTURES to a JSON array of ordered one-shot triggers (each entry may carry a
// count, a designated label, an optional operation scope, a targeted refreshToken and, for
// playlist-add-hold, a holdMs window):
//
//   refresh-invalid-grant   refresh_token returns 400 {"error":"invalid_grant"}; exchange mints a
//                           short-lived access token while a matching refresh trigger is pending.
//                           Each authorization_code exchange mints a sequential refresh token
//                           (dev-refresh-token-N), and an entry's optional `refreshToken` scopes
//                           the trigger to that token so one revocation stays armed across later
//                           reconnects.
//   playlist-add-fail       playlist add-items returns a 500 envelope without Retry-After
//   playlist-add-hold       holds a successful add-items response for holdMs (default 1000)
//   playlist-gone           playlist add-items returns 404 as if the label playlist was deleted;
//                           `label` matches the playlist's name and an optional `track` narrows the
//                           trigger to an add that includes that track id or ISRC
//   quota-exceeded          the next matching API call returns 429 with reason QUOTA_EXCEEDED
//
// The single fixture credential pair is the dev-only secret the acceptance runbook injects as
// SPOTIFY_CLIENT_SECRET — it only ever works against this stub. Point the API at it with
// SPOTIFY_AUTH_URI / SPOTIFY_API_URI and the SPA at it with VITE_SPOTIFY_AUTHORIZE_URL.
//
// The HTTP server holds idle keep-alive connections open for five minutes, matching the API's
// OkHttp connection pool, so a reused pooled socket is never one the stub already closed.
//
// Zero dependencies. Run with: SPOTIFY_STUB_PORT=8124 node scripts/spotify-stub.mjs

import { createServer as createHttpServer } from "node:http";
import { pathToFileURL } from "node:url";

export const DEFAULT_PORT = 8124;
export const DEFAULT_CLIENT_ID = "5a5af3ea4d104213872ebff79136fcda";
export const DEFAULT_CLIENT_SECRET = "dev-spotify-client-secret";
export const DEV_USER_ID = "dev-user";
export const AUTHORIZATION_CODE = "dev-authorization-code";
export const SCOPE =
  "playlist-modify-public playlist-modify-private playlist-read-private playlist-read-collaborative";

const KEEP_ALIVE_TIMEOUT_MS = 300000;
const DEFAULT_EXPIRES_IN = 3600;
const SHORT_LIVED_EXPIRES_IN = 1;
const REFRESH_TOKEN_PREFIX = "dev-refresh-token";
const DEFAULT_HOLD_MS = 1000;
const SEARCH_MAX_LIMIT = 10;
const SEARCH_MAX_DEPTH = 1000;
const ALBUM_IDS_MAX = 20;
const TRACK_IDS_MAX = 100;

const DEFAULT_PLAYLISTS = [
  {
    id: "4pX2kL9sQe7mN1vT8wYb3C",
    name: "pick",
    trackCount: 132,
    tracks: [
      { id: "fixture-soundeo", name: "One Night", artists: ["Technogen"] },
      { id: "fixture-outside", name: "Missing Song", artists: ["Other Artist"] },
      { id: "fixture-unresolved", name: "Broken Lookup", artists: ["Broken Artist"] },
    ],
  },
  { id: "7rB5nM3dF6hJ2kP9xQwZ4e", name: "in soundeo", trackCount: 57 },
  { id: "2sW8cV4gT1yH6uJ3zXaN7m", name: "not in soundeo", trackCount: 75 },
];

const FIXTURE_NAMES = new Set([
  "refresh-invalid-grant",
  "playlist-add-fail",
  "playlist-add-hold",
  "playlist-gone",
  "quota-exceeded",
]);
const DEFAULT_FIXTURE_OPERATIONS = {
  "refresh-invalid-grant": "refresh_token",
  "playlist-add-fail": "playlist_add",
  "playlist-add-hold": "playlist_add",
  "playlist-gone": "playlist_add",
};
const PLAYLIST_ADD_FIXTURES = [
  "playlist-add-fail",
  "playlist-add-hold",
  "playlist-gone",
  "quota-exceeded",
];
const QUOTA_FIXTURES = ["quota-exceeded"];

const DEFAULT_CATALOG = [
  {
    name: "Monstercat",
    artistId: "artist-monstercat",
    artistName: "Monstercat Artist",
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
    artistId: "artist-ncs",
    artistName: "NCS Artist",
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
  {
    name: "Fixture Label",
    artistId: "artist-fixture-label",
    artistName: "Fixture Label Artist",
    albums: [
      {
        id: "album-fixture-1",
        name: "Fixture Label Known Vol. 1",
        release_date: "2023-09-01",
        tracks: [
          { id: "trk-fixture-1", name: "Fixture Label Known Track", isrc: "USFIX2300001" },
        ],
      },
      {
        id: "album-fixture-2",
        name: "Fixture Label New Vol. 2",
        release_date: "2023-10-01",
        tracks: [
          { id: "trk-fixture-2", name: "Fixture Label New Track", isrc: "USFIX2300002" },
        ],
      },
    ],
  },
  {
    name: "Fixture Label Vault",
    artistId: "artist-fixture-vault",
    artistName: "Fixture Label Vault Artist",
    owner: "Fixture Label",
    albums: [
      {
        id: "album-fixture-3",
        name: "Fixture Label Vault Vol. 1",
        release_date: "2023-11-01",
        tracks: [
          { id: "trk-fixture-3", name: "Fixture Label Vault Track", isrc: "USFIX2300003" },
        ],
      },
    ],
  },
  {
    name: "Arcane Music",
    artistId: "artist-arcane",
    artistName: "Arcane Artist",
    albums: [
      {
        id: "album-arcane-1",
        name: "Arcane Single",
        release_date: "2023-12-01",
        tracks: [{ id: "trk-arcane-1", name: "Arcane Track", isrc: "USARC2300001" }],
      },
    ],
  },
  {
    name: "Fixture Label Encore",
    artistId: "artist-fixture-encore",
    artistName: "Fixture Label Encore Artist",
    albums: [
      {
        id: "album-fixture-4",
        name: "Fixture Label Encore Vol. 1",
        release_date: "2024-01-05",
        tracks: [
          { id: "trk-fixture-4", name: "Fixture Label Encore Track", isrc: "USFIX2300004" },
        ],
      },
    ],
  },
  {
    name: "Follow Fixture",
    artistId: "artist-follow-fixture",
    artistName: "Follow Fixture Artist",
    albums: [
      {
        id: "album-follow-fixture-1",
        name: "Follow Fixture Vol. 1",
        release_date: "2023-12-15",
        tracks: [
          { id: "trk-follow-fixture-1", name: "Follow Fixture Track", isrc: "USFLW2300001" },
        ],
      },
    ],
  },
];

function releaseDatePrecision(releaseDate) {
  if (releaseDate.length === 4) return "year";
  if (releaseDate.length === 7) return "month";
  return "day";
}

function normalizeCatalog(catalog) {
  const labels = catalog.map((label) => {
    const artistId = label.artistId ?? "artist-fixture";
    const artistName = label.artistName ?? "Fixture Artist";
    const ownerName = label.owner ?? label.name;
    return {
      name: label.name,
      albums: label.albums.map((album) => ({
        id: album.id,
        name: album.name,
        release_date: album.release_date,
        release_date_precision:
          album.release_date_precision ?? releaseDatePrecision(album.release_date),
        album_type: album.album_type ?? "album",
        // The backend keeps the Spotify-reported album.label verbatim (ADR 0002): the alias key
        // normalizes it and only P-type copyrights yield a normalized owner key.
        label: label.name,
        copyrights: [{ text: `${album.release_date.slice(0, 4)} ${ownerName}`, type: "P" }],
        tracks: album.tracks.map((track) => ({
          id: track.id,
          name: track.name,
          isrc: track.isrc,
          albumId: album.id,
          artistId,
          artistName,
        })),
      })),
    };
  });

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

function isJsonContentType(headers) {
  const value = header(headers, "content-type") ?? "";
  return value.split(";")[0].trim().toLowerCase() === "application/json";
}

function json(status, payload, headers = {}) {
  return {
    status,
    headers: { "content-type": "application/json", ...headers },
    body: JSON.stringify(payload),
  };
}

function apiError(status, message, { reason, headers } = {}) {
  const error = { status, message };
  if (reason) error.reason = reason;
  return json(status, { error }, headers);
}

function quotaError() {
  return apiError(429, "API rate limit exceeded", {
    reason: "QUOTA_EXCEEDED",
    headers: { "retry-after": "1" },
  });
}

function parseJsonBody(body) {
  if (!body) return { value: {} };
  let value;
  try {
    value = JSON.parse(body);
  } catch {
    return { error: apiError(400, "Malformed JSON body") };
  }
  if (value === null || typeof value !== "object" || Array.isArray(value)) {
    return { error: apiError(400, "Request body must be a JSON object") };
  }
  return { value };
}

export function parseFixtures(raw) {
  if (raw == null || raw === "") return [];
  let parsed;
  try {
    parsed = JSON.parse(raw);
  } catch {
    throw new Error("SPOTIFY_STUB_FIXTURES must be valid JSON");
  }
  if (!Array.isArray(parsed)) {
    throw new Error("SPOTIFY_STUB_FIXTURES must be a JSON array");
  }
  return parsed;
}

function normalizeFixtureEntry(entry, index) {
  if (entry === null || typeof entry !== "object" || Array.isArray(entry)) {
    throw new Error(`Fixture #${index} must be an object`);
  }
  const fixture = entry.fixture;
  if (!FIXTURE_NAMES.has(fixture)) {
    throw new Error(`Unknown fixture: ${fixture}`);
  }
  const count = entry.count ?? 1;
  if (!Number.isInteger(count) || count < 1) {
    throw new Error(`Fixture ${fixture} count must be a positive integer`);
  }
  const holdMs = entry.holdMs ?? DEFAULT_HOLD_MS;
  if (typeof holdMs !== "number" || !Number.isFinite(holdMs) || holdMs < 0) {
    throw new Error(`Fixture ${fixture} hold window must be a non-negative number`);
  }
  const refreshToken = entry.refreshToken ?? null;
  if (refreshToken !== null) {
    if (fixture !== "refresh-invalid-grant") {
      throw new Error(`Fixture ${fixture} does not accept a refresh token target`);
    }
    if (typeof refreshToken !== "string" || refreshToken.trim() === "") {
      throw new Error(`Fixture ${fixture} refresh token must be a non-empty string`);
    }
  }
  const track = entry.track ?? null;
  if (track !== null) {
    if (fixture !== "playlist-gone") {
      throw new Error(`Fixture ${fixture} does not accept a track target`);
    }
    if (typeof track !== "string" || track.trim() === "") {
      throw new Error(`Fixture ${fixture} track must be a non-empty string`);
    }
  }
  const trigger = {
    fixture,
    operation: entry.operation ?? DEFAULT_FIXTURE_OPERATIONS[fixture] ?? null,
    label: entry.label ?? null,
    refreshToken,
    track,
    holdMs,
    consumed: false,
  };
  return Array.from({ length: count }, () => ({ ...trigger }));
}

function normalizeFixtures(fixtures = []) {
  if (!Array.isArray(fixtures)) {
    throw new Error("fixtures must be an array");
  }
  return fixtures.flatMap(normalizeFixtureEntry);
}

function albumHeader(album) {
  return {
    id: album.id,
    name: album.name,
    release_date: album.release_date,
    release_date_precision: album.release_date_precision,
    album_type: album.album_type,
    label: album.label,
    copyrights: album.copyrights,
  };
}

function simplifiedAlbum(album) {
  return {
    id: album.id,
    name: album.name,
    release_date: album.release_date,
    release_date_precision: album.release_date_precision,
    album_type: album.album_type,
    total_tracks: album.tracks.length,
  };
}

function trackJson(track, album) {
  return {
    id: track.id,
    name: track.name,
    artists: [{ id: track.artistId, name: track.artistName }],
    album: simplifiedAlbum(album),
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

function paginate(items, offset, limit) {
  return items.slice(offset, offset + limit);
}

function parseSearchPaging(searchParams) {
  const rawLimit = searchParams.get("limit");
  const rawOffset = searchParams.get("offset");
  const limit = rawLimit === null ? SEARCH_MAX_LIMIT : Number(rawLimit);
  const offset = rawOffset === null ? 0 : Number(rawOffset);
  if (!Number.isInteger(limit) || limit < 1 || limit > SEARCH_MAX_LIMIT) {
    return { error: apiError(400, `limit must be between 1 and ${SEARCH_MAX_LIMIT}`) };
  }
  if (!Number.isInteger(offset) || offset < 0) {
    return { error: apiError(400, "offset must be a non-negative integer") };
  }
  if (offset + limit > SEARCH_MAX_DEPTH) {
    return { error: apiError(400, `offset + limit must not exceed ${SEARCH_MAX_DEPTH}`) };
  }
  return { limit, offset };
}

function parseIds(searchParams, max) {
  const raw = searchParams.get("ids");
  if (raw === null || raw.trim() === "") {
    return { error: apiError(400, "ids parameter is required") };
  }
  const ids = raw
    .split(",")
    .map((id) => id.trim())
    .filter(Boolean);
  if (ids.length === 0) {
    return { error: apiError(400, "ids parameter is required") };
  }
  if (ids.length > max) {
    return { error: apiError(400, `too many ids: maximum is ${max}`) };
  }
  return { ids };
}

function matchPlaylistCreate(method, pathname) {
  return method === "POST" && pathname === "/v1/me/playlists";
}

function matchPlaylistItems(method, pathname) {
  if (method !== "GET" && method !== "POST" && method !== "DELETE") return null;
  const match = /^\/v1\/playlists\/([^/]+)\/items$/.exec(pathname);
  return match ? { playlistId: match[1] } : null;
}

function matchPlaylistMetadata(method, pathname) {
  if (method !== "GET") return null;
  const match = /^\/v1\/playlists\/([^/]+)$/.exec(pathname);
  return match ? { playlistId: match[1] } : null;
}

function trackIdFromUri(uri) {
  if (typeof uri !== "string") return null;
  const match = /^spotify:track:(.+)$/.exec(uri);
  return match ? match[1] : null;
}

function apiOperation(method, pathname) {
  if (pathname === "/v1/me" && method === "GET") return "me";
  if (pathname === "/v1/search" && method === "GET") return "search";
  if ((pathname === "/v1/albums" || pathname.startsWith("/v1/albums/")) && method === "GET") {
    return "albums";
  }
  if (pathname === "/v1/tracks" && method === "GET") return "tracks";
  if (/^\/v1\/tracks\/[^/]+$/.test(pathname) && method === "GET") return "tracks";
  if (/^\/v1\/artists\/[^/]+\/albums$/.test(pathname) && method === "GET") {
    return "artist_albums";
  }
  if (matchPlaylistCreate(method, pathname)) return "playlist_create";
  if (matchPlaylistItems(method, pathname)) {
    return method === "POST" ? "playlist_add" : "playlist_items";
  }
  if (matchPlaylistMetadata(method, pathname)) return "playlist_metadata";
  return null;
}

function labelMatches(designated, context) {
  if (!context) return false;
  const wanted = designated.trim().toLowerCase();
  const labels = context.labels ?? [];
  if (labels.length > 0) {
    return labels.some((label) => label.trim().toLowerCase() === wanted);
  }
  return (context.playlistName ?? "").toLowerCase().includes(wanted);
}

function playlistNameMatches(designated, context) {
  if (!context) return false;
  return (context.playlistName ?? "").trim().toLowerCase() === designated.trim().toLowerCase();
}

function trackMatches(designated, context) {
  const wanted = designated.trim().toLowerCase();
  return (context?.tracks ?? []).some(
    (track) =>
      (track.id ?? "").toLowerCase() === wanted || (track.isrc ?? "").toLowerCase() === wanted,
  );
}

export function createStub({
  clientId = DEFAULT_CLIENT_ID,
  clientSecret = DEFAULT_CLIENT_SECRET,
  catalog = DEFAULT_CATALOG,
  playlistFixtures = DEFAULT_PLAYLISTS,
  fixtures = [],
} = {}) {
  const data = normalizeCatalog(catalog);
  const playlists = [];
  const fixturePlaylists = new Map(
    playlistFixtures.map((fixture) => [
      fixture.id,
      {
        id: fixture.id,
        name: fixture.name,
        uris: (fixture.tracks ?? []).map((track) => `spotify:track:${track.id}`),
      },
    ]),
  );
  const fixtureTracks = new Map(
    playlistFixtures.flatMap((fixture) =>
      (fixture.tracks ?? []).map((track) => [track.id, track]),
    ),
  );
  const triggers = normalizeFixtures(fixtures);
  let playlistSequence = 0;
  let exchangeSequence = 0;

  function matchesTrigger(
    trigger,
    { operation = null, context = null, refreshToken = null } = {},
  ) {
    if (trigger.consumed) return false;
    if (trigger.operation !== null && trigger.operation !== operation) return false;
    if (trigger.label !== null) {
      const matched =
        trigger.fixture === "playlist-gone"
          ? playlistNameMatches(trigger.label, context)
          : labelMatches(trigger.label, context);
      if (!matched) return false;
    }
    if (trigger.track !== null && !trackMatches(trigger.track, context)) return false;
    if (trigger.refreshToken !== null && trigger.refreshToken !== refreshToken) return false;
    return true;
  }

  function takeFault(
    operation,
    { context = null, allowedFixtures = null, refreshToken = null } = {},
  ) {
    const index = triggers.findIndex((trigger) => {
      if (allowedFixtures && !allowedFixtures.includes(trigger.fixture)) return false;
      return matchesTrigger(trigger, { operation, context, refreshToken });
    });
    if (index === -1) return null;
    triggers[index].consumed = true;
    return triggers[index];
  }

  function hasPendingFixture(fixture, operation, refreshToken = null) {
    return triggers.some(
      (trigger) =>
        trigger.fixture === fixture && matchesTrigger(trigger, { operation, refreshToken }),
    );
  }

  function findTrackAlbum(trackId) {
    const track = data.tracksById.get(trackId);
    return track ? findAlbum(data, track.albumId) : null;
  }

  function playlistContext(playlist, uris) {
    const labels = [];
    const tracks = [];
    for (const uri of uris) {
      const trackId = trackIdFromUri(uri);
      const track = trackId ? data.tracksById.get(trackId) : null;
      if (trackId) tracks.push({ id: trackId, isrc: track?.isrc ?? null });
      const album = trackId ? findTrackAlbum(trackId) : null;
      if (album?.label) labels.push(album.label);
    }
    return { labels, playlistName: playlist.name ?? "", tracks };
  }

  function playlistItems(playlist) {
    const items = playlist.uris.map((uri) => {
      const id = trackIdFromUri(uri) ?? uri;
      const track = data.tracksById.get(id);
      const album = track ? findTrackAlbum(id) : null;
      const fixtureTrack = fixtureTracks.get(id);
      let payload;
      if (track) {
        payload = { ...trackJson(track, album), uri };
      } else if (fixtureTrack) {
        payload = {
          id,
          name: fixtureTrack.name,
          artists: (fixtureTrack.artists ?? []).map((name) => ({ name })),
          uri,
        };
      } else {
        payload = { id, name: id, uri };
      }
      return { added_at: "1970-01-01T00:00:00Z", track: payload };
    });
    return {
      items,
      total: items.length,
      limit: items.length,
      offset: 0,
    };
  }

  function findPlaylist(playlistId) {
    return playlists.find((candidate) => candidate.id === playlistId) ?? fixturePlaylists.get(playlistId);
  }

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
        expires_in: DEFAULT_EXPIRES_IN,
      });
    }
    if (grantType === "authorization_code") {
      if (!form.get("code")) {
        return json(400, { error: "invalid_request", error_description: "missing code" });
      }
      exchangeSequence += 1;
      const refreshToken = `${REFRESH_TOKEN_PREFIX}-${exchangeSequence}`;
      const expiresIn = hasPendingFixture("refresh-invalid-grant", "refresh_token", refreshToken)
        ? SHORT_LIVED_EXPIRES_IN
        : DEFAULT_EXPIRES_IN;
      return json(200, {
        access_token: "dev-user-access-token",
        token_type: "Bearer",
        scope: SCOPE,
        expires_in: expiresIn,
        refresh_token: refreshToken,
      });
    }
    if (grantType === "refresh_token") {
      const refreshToken = form.get("refresh_token");
      if (!refreshToken) {
        return json(400, { error: "invalid_request", error_description: "missing refresh_token" });
      }
      const fault = takeFault("refresh_token", {
        allowedFixtures: ["refresh-invalid-grant"],
        refreshToken,
      });
      if (fault) {
        return json(400, { error: "invalid_grant" });
      }
      return json(200, {
        access_token: "dev-refreshed-access-token",
        token_type: "Bearer",
        scope: SCOPE,
        expires_in: DEFAULT_EXPIRES_IN,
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
    const paging = parseSearchPaging(searchParams);
    if (paging.error) return paging.error;
    const { limit, offset } = paging;

    const query = searchParams.get("q") ?? "";
    const type = searchParams.get("type");

    if (type === "track") {
      const isrc = query.replace(/^\s*isrc:/i, "").replaceAll('"', "").trim().toUpperCase();
      const track = data.trackByIsrc.get(isrc);
      const album = track ? findAlbum(data, track.albumId) : null;
      const tracks = track && album ? [trackJson(track, album)] : [];
      return json(200, {
        tracks: {
          items: paginate(tracks, offset, limit),
          limit,
          offset,
          total: tracks.length,
        },
        albums: { items: [], limit, offset, total: 0 },
      });
    }

    if (type === "album") {
      const match = /label:\s*"?([^"]+)"?/i.exec(query);
      const label = match ? findLabel(data, match[1]) : null;
      const albums = label ? label.albums.map((album) => albumJson(album)) : [];
      return json(200, {
        albums: {
          items: paginate(albums, offset, limit),
          limit,
          offset,
          total: albums.length,
        },
        tracks: { items: [], limit, offset, total: 0 },
      });
    }

    return apiError(400, "Unsupported search type");
  }

  function handleAlbums({ pathname, searchParams }) {
    if (pathname === "/v1/albums") {
      const parsed = parseIds(searchParams, ALBUM_IDS_MAX);
      if (parsed.error) return parsed.error;
      const albums = parsed.ids.map((id) => {
        const album = findAlbum(data, id);
        return album ? albumJson(album) : null;
      });
      return json(200, { albums });
    }

    const id = pathname.slice("/v1/albums/".length);
    const album = findAlbum(data, id);
    if (!album) return apiError(404, `Album not found: ${id}`);
    return json(200, albumJson(album));
  }

  function handleArtistAlbums({ pathname, searchParams }) {
    const match = /^\/v1\/artists\/([^/]+)\/albums$/.exec(pathname);
    if (!match) return apiError(404, "Artist not found");
    const artistId = match[1];
    const rawLimit = searchParams.get("limit");
    const rawOffset = searchParams.get("offset");
    const limit = rawLimit === null ? 20 : Number(rawLimit);
    const offset = rawOffset === null ? 0 : Number(rawOffset);
    if (!Number.isInteger(limit) || limit < 1 || limit > 50) {
      return apiError(400, "limit must be between 1 and 50");
    }
    if (!Number.isInteger(offset) || offset < 0) {
      return apiError(400, "offset must be a non-negative integer");
    }
    const albums = [];
    for (const label of data.labels) {
      for (const album of label.albums) {
        const credited = album.tracks.some((track) =>
          trackJson(track, album).artists.some((artist) => artist.id === artistId),
        );
        if (credited) {
          albums.push({
            ...simplifiedAlbum(album),
            artists: [{ id: artistId, name: "Fixture Artist" }],
          });
        }
      }
    }
    return json(200, {
      items: paginate(albums, offset, limit),
      limit,
      offset,
      total: albums.length,
    });
  }

  function handleTracks({ searchParams }) {
    const parsed = parseIds(searchParams, TRACK_IDS_MAX);
    if (parsed.error) return parsed.error;
    const tracks = parsed.ids.map((id) => {
      const track = data.tracksById.get(id);
      if (!track) return null;
      const album = findAlbum(data, track.albumId);
      return trackJson(track, album);
    });
    return json(200, { tracks });
  }

  function handleTrack({ pathname }) {
    const id = pathname.slice("/v1/tracks/".length);
    const track = data.tracksById.get(id);
    if (!track) return apiError(404, `Track not found: ${id}`);
    const album = findAlbum(data, track.albumId);
    return json(200, trackJson(track, album));
  }

  function handlePlaylist({ method, pathname, headers, body }) {
    if (matchPlaylistCreate(method, pathname)) {
      if (!isJsonContentType(headers)) {
        return apiError(400, "Content-Type must be application/json");
      }
      const parsed = parseJsonBody(body);
      if (parsed.error) return parsed.error;
      playlistSequence += 1;
      const playlist = {
        id: `acceptance-playlist-${playlistSequence}`,
        name: parsed.value.name ?? "acceptance playlist",
        uris: [],
      };
      playlists.push(playlist);
      return json(201, { id: playlist.id, name: playlist.name });
    }

    const metadataMatch = matchPlaylistMetadata(method, pathname);
    if (metadataMatch) {
      const fixture = playlistFixtures.find(
        (candidate) => candidate.id === metadataMatch.playlistId,
      );
      const created = playlists.find((candidate) => candidate.id === metadataMatch.playlistId);
      if (!fixture && !created) return apiError(404, "Playlist not found");
      return json(200, {
        id: metadataMatch.playlistId,
        name: fixture ? fixture.name : created.name,
        tracks: { total: fixture ? fixture.trackCount : created.uris.length },
      });
    }

    const itemsMatch = matchPlaylistItems(method, pathname);
    if (!itemsMatch) return null;

    const playlist = findPlaylist(itemsMatch.playlistId);
    if (!playlist) return apiError(404, "Playlist not found");

    if (method === "GET") {
      return json(200, playlistItems(playlist));
    }

    if (!isJsonContentType(headers)) {
      return apiError(400, "Content-Type must be application/json");
    }
    const parsed = parseJsonBody(body);
    if (parsed.error) return parsed.error;

    if (method === "DELETE") {
      const removedIds = new Set(
        (Array.isArray(parsed.value.items) ? parsed.value.items : [])
          .map((item) => trackIdFromUri(item?.uri ?? ""))
          .filter(Boolean),
      );
      playlist.uris = playlist.uris.filter((uri) => !removedIds.has(trackIdFromUri(uri)));
      return json(200, { snapshot_id: `stub-snapshot-${playlist.uris.length}` });
    }

    const uris = Array.isArray(parsed.value.uris) ? parsed.value.uris : [];

    const fault = takeFault("playlist_add", {
      context: playlistContext(playlist, uris),
      allowedFixtures: PLAYLIST_ADD_FIXTURES,
    });
    if (fault?.fixture === "quota-exceeded") return quotaError();
    if (fault?.fixture === "playlist-add-fail") {
      return apiError(500, "Playlist add failed");
    }
    if (fault?.fixture === "playlist-gone") {
      return apiError(404, "Playlist not found");
    }

    playlist.uris.push(...uris);
    const response = json(201, { snapshot_id: `stub-snapshot-${playlist.uris.length}` });
    if (fault?.fixture === "playlist-add-hold") {
      response.delayMs = fault.holdMs;
    }
    return response;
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
      return apiError(401, "Invalid access token");
    }

    const operation = apiOperation(method, pathname);
    if (operation && operation !== "playlist_add") {
      const fault = takeFault(operation, { allowedFixtures: QUOTA_FIXTURES });
      if (fault) return quotaError();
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

    if (/^\/v1\/tracks\/[^/]+$/.test(pathname) && method === "GET") {
      return handleTrack({ pathname });
    }

    if (/^\/v1\/artists\/[^/]+\/albums$/.test(pathname) && method === "GET") {
      return handleArtistAlbums({ pathname, searchParams });
    }

    const playlist = handlePlaylist({ method, pathname, headers, body });
    if (playlist) return playlist;

    return apiError(404, "Not found");
  }

  return { handle, playlists };
}

export function createServer({ stub = createStub() } = {}) {
  const server = createHttpServer((request, response) => {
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
      const send = () => {
        if (response.writableEnded || response.destroyed) return;
        response.writeHead(result.status, result.headers);
        response.end(result.body);
      };
      if (result.delayMs && result.delayMs > 0) {
        setTimeout(send, result.delayMs);
      } else {
        send();
      }
    });
  });
  // The Node default closes idle sockets after 5s while the API's OkHttp pool
  // keeps them for minutes, so a reused pooled connection fails the next write;
  // hold idle connections open for the acceptance run's lifetime instead.
  server.keepAliveTimeout = KEEP_ALIVE_TIMEOUT_MS;
  server.headersTimeout = KEEP_ALIVE_TIMEOUT_MS + 1000;
  return server;
}

const isMain = process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href;
if (isMain) {
  const host = "127.0.0.1";
  const port = Number(process.env.SPOTIFY_STUB_PORT ?? DEFAULT_PORT);
  const fixtures = parseFixtures(process.env.SPOTIFY_STUB_FIXTURES);
  createServer({ stub: createStub({ fixtures }) }).listen(port, host, () => {
    console.log(`spotify-stub listening on http://${host}:${port}`);
  });
}
