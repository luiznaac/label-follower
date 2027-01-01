// ISRC — International Standard Recording Code. 12 chars: 2-letter country,
// 3 alphanumeric registrant, 2-digit year, 5-digit designation. Often written
// with an "ISRC" label or separators (ISRC: US-RC1-17-00001) — we strip those.

const ISRC_RE = /^[A-Z]{2}[A-Z0-9]{3}[0-9]{7}$/;
const ISRC_LABEL_RE = /^ISRC[\s:-]+/i;

/** Trim, drop an optional leading "ISRC" label, drop spaces and hyphens, uppercase. */
export function normalizeIsrc(raw: string): string {
  return raw.trim().replace(ISRC_LABEL_RE, "").replace(/[\s-]/g, "").toUpperCase();
}

export function isValidIsrc(raw: string): boolean {
  return ISRC_RE.test(normalizeIsrc(raw));
}
