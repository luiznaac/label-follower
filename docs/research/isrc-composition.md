---
source: ISO 3901:2019; IFPI ISRC Handbook 4th ed. 2021; IFPI Bulletin 2015/01; Spotify Web API docs (Search for Item, Get Track); community sources below
branch: research/isrc-format
date: 2026-12-29
---

# ISRC composition and canonical validation rule

Research note for [issue #141](https://github.com/luiznaac/label-follower/issues/141) (wayfinder research ticket under the map [#126](https://github.com/luiznaac/label-follower/issues/126)), feeding the [Error taxonomy and HTTP mapping](https://github.com/luiznaac/label-follower/issues/129) decision on backend ISRC validation.

## Structure (primary: ISO 3901:2019, IFPI ISRC Handbook 4th ed. 2021)

- An ISRC is 12 characters in four elements: prefix code (5) = country code (2 letters `A-Z`) + registrant code (3 alphanumeric `A-Z0-9`); year of reference (2 digits); designation code (5 digits, `00000`–`99999`). ISO 3901:2019 §4.1–§4.4; IFPI Bulletin 2015/01 syntax table.
- There is no check digit: ISO 3901 defines syntax only; IFPI Bulletin 2015/01 defines position/character-set rules per element, no checksum.
- Year of reference: last two digits of the year the ISRC was assigned (not release year, no century); ISO sets no numeric range rule and lets the Registration Authority authorise "other schemes" (e.g. some prefixes restrict year 26+).
- The country code must be an IFPI-allocated two-letter prefix, not any ISO 3166-1 alpha-2 code; IFPI's allocated-code list includes non-ISO codes (QM, QZ, QT, QN, CP, VV, ZZ, XK, UK, ...). No public registry of allocated 5-character prefixes or registrant ranges exists, so structure + prefix list is the practical validation ceiling.
- Canonical/normative form is the compact 12 uppercase characters with no separators. IFPI ISRC Handbook §5: "The normative form of an ISRC is the sequence of 12 characters... The letters 'ISRC' (the space) and the hyphens do not form part of the ISRC." The display form `ISRC CC-XXX-YY-NNNNN` is informative only.
- Lowercase: IFPI ISRC Handbook §3.3.1 recommends mapping lower-case letters to their upper-case equivalents before validating or using codes; Bulletin 2015/01: lowercase "should be interpreted as uppercase A-Z", and preceding characters, spaces or hyphens should be stripped before validation.

## Spotify behaviour (primary: Spotify Web API docs; corroborated by community reports)

- Spotify documents `isrc` only as a track-only search field filter (`q=isrc:<code>`) with no documented example or case/normalization rule; the documented canonical query form is the compact 12-character code.
- Community reports say Spotify matches the query against the stored catalog string rather than normalising: lowercase queries miss uppercase catalog entries and hyphenated queries miss compact entries, and malformed lowercase ISRC values exist in Spotify's catalog. Normalising queries improves hit rate but cannot guarantee a match.
- `external_ids` is deprecated and optional on Track objects (removed in the Feb 2026 changelog, reverted in March 2026): treat `external_ids.isrc` as optional and defensively nullable.
- Query operators are fragile: `isrc:` must be one URL-encoded query parameter with no boolean operators, and quoting can reduce wrong matches.

## Input variants seen in the wild

- Leading `ISRC ` / `ISRC:` / `ISRC-` label, standard hyphen grouping `CC-XXX-YY-NNNNN`, lowercase, surrounding spaces, and stray separators/underscores/dots from distributor or spreadsheet pastes.
- Normalization guidance (IFPI Handbook, Bulletin 2015/01, python-stdnum `isrc.validate`): strip separators/label, uppercase, then validate length/alphabet/prefix.

## Recommended backend rule

1. Normalize: trim; strip an optional leading `ISRC` label followed by whitespace/colon/hyphen; strip spaces and hyphens; uppercase.
2. Validate: `^[A-Z]{2}[A-Z0-9]{3}[0-9]{7}$` (compact 12-character form). Optionally require element 1 to be in IFPI's allocated-prefix list. Never validate a check digit.
3. Canonical output sent to Spotify: the uppercase compact 12-character string.
4. The SPA rule (`frontend/src/lib/isrc.ts`: strip spaces/hyphens + uppercase, then `^[A-Z]{2}[A-Z0-9]{3}[0-9]{7}$`) is structurally correct but does not strip a leading `ISRC` label; keep SPA and backend aligned on the same rule (or let the backend own normalization and the SPA only pre-check shape).
5. A well-formed but unknown ISRC is not-found (404 `resource_not_found`); a malformed string is invalid input (400 `invalid_argument`).

## Community sources

- `author`: DONTBLINKMUSIC
  `venue`: discourse
  `date`: 2022-12-22
  `permalink`: https://community.spotify.com/t5/Spotify-for-Developers/Web-Api-Search-ISRCs-with-dashes-and-lowercases/td-p/5477811
  Claim summary: Spotify Search does not find `USCGH1886410` for catalog value `uscgh1886410` nor `GBSMU4246985` for `GB-SMU-42-46985`; matching is against the stored string.

- `author`: Forc
  `venue`: discourse
  `date`: 2021-12-14
  `permalink`: https://community.metabrainz.org/t/fetching-isrcs-from-spotify/20910?page=11
  Claim summary: Spotify holds some ISRCs with lowercase letters, so uppercase lookups miss them.

- `author`: dpr
  `venue`: discourse
  `date`: 2021-12-23
  `permalink`: https://community.metabrainz.org/t/fetching-isrcs-from-spotify/20910?page=11
  Claim summary: the ISRC specification is upper-case and recommends mapping lower-case letters to upper-case before validating or using codes.

- `author`: Oliver Hamlet
  `venue`: blog
  `date`: 2024-12-28
  `permalink`: https://blog.ortham.net/posts/2024-12-28-spotify-streaming-history-part-2/
  Claim summary: 172 of the Spotify tracks in a 14,671-track sample had non-uppercase ISRCs and had to be uppercased before matching.

- `author`: anonymous
  `venue`: stackoverflow
  `date`: 2016-02-04
  `permalink`: https://stackoverflow.com/q/35188813
  Claim summary: accepted answers query Spotify with the compact 12-character uppercase `isrc:` value.
