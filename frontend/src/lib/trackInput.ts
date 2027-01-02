// Mirrors the backend TrackInput parser (models/TrackInput.kt): an input is either an
// ISRC (normalized by lib/isrc.ts) or a Spotify track link / URI.

import { isValidIsrc, normalizeIsrc } from "./isrc.ts";

export type ParsedTrackInput =
  { kind: "isrc"; value: string } | { kind: "spotifyId"; value: string };

const SPOTIFY_URI_PREFIX = "spotify:track:";
const SPOTIFY_HOST = "open.spotify.com";
const TRACK_SEGMENT = "track";
const TRACK_ID_RE = /^[A-Za-z0-9][A-Za-z0-9-]*$/;
const LOCALE_SEGMENT_RE = /^(intl-[a-z]{2}(-[a-z]{2})?|[a-z]{2}(-[a-z]{2})?)$/i;

/** Parses a raw track input, returning null for malformed input. */
export function parseTrackInput(raw: string): ParsedTrackInput | null {
  const trimmed = raw.trim();
  if (trimmed.length === 0) return null;

  const uriId = spotifyUriId(trimmed);
  if (uriId !== null) return { kind: "spotifyId", value: uriId };

  const urlId = spotifyUrlId(trimmed);
  if (urlId !== null) return { kind: "spotifyId", value: urlId };

  if (isValidIsrc(trimmed)) return { kind: "isrc", value: normalizeIsrc(trimmed) };

  return null;
}

export function isValidTrackInput(raw: string): boolean {
  return parseTrackInput(raw) !== null;
}

function spotifyUriId(raw: string): string | null {
  if (!raw.toLowerCase().startsWith(SPOTIFY_URI_PREFIX)) return null;
  return validTrackId(raw.slice(SPOTIFY_URI_PREFIX.length));
}

function spotifyUrlId(raw: string): string | null {
  if (!/^https?:\/\//i.test(raw)) return null;
  let url: URL;
  try {
    url = new URL(raw);
  } catch {
    return null;
  }
  if (url.host.toLowerCase() !== SPOTIFY_HOST) return null;
  const segments = url.pathname.split("/").filter((segment) => segment.length > 0);
  const isTrack =
    (segments.length === 2 && segments[0].toLowerCase() === TRACK_SEGMENT) ||
    (segments.length === 3 &&
      LOCALE_SEGMENT_RE.test(segments[0]) &&
      segments[1].toLowerCase() === TRACK_SEGMENT);
  if (!isTrack) return null;
  return validTrackId(segments[segments.length - 1]);
}

function validTrackId(candidate: string): string | null {
  return TRACK_ID_RE.test(candidate) ? candidate : null;
}
