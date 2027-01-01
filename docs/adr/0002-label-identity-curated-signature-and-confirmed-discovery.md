# Label identity is a curated signature and discovery is evidence-backed with confirmation

label-follower must decide whether a Spotify release belongs to a label the user follows. The current code matches a case-sensitive display name plus fuzzy copyright overlap while persistence looks up an exact `canonical_name`, and album cleaning strips years and suffixes that do not match how labels actually appear. That splits one label across spellings and silently merges unrelated labels that share a distributor. This record replaces fuzzy matching with a curated label signature, exact-match rules, and an explicit confirmation flow for evidence-backed candidates.

Status: accepted on 2026-12-31.

## Decision

1. **Canonicalization is fixed and does not strip suffixes or years.** A label's canonical key is Unicode NFKC, trim, collapse internal whitespace, and locale-invariant lowercase. A canonical display name is the Spotify-reported `album.label` string. There is no legal-suffix or year stripping. A ℗ owner key is computed from P-type copyright entries only, stripping a leading `℗`/`(P)`/`©`/`(C)` plus a four-digit year, then applying the same normalization.
2. **A label is a curated signature.** It holds a canonical/display name, an alias set (accepted raw `album.label` strings normalized into alias keys), a normalized P-type ℗ owner set, and an accepted artist roster. The signature is seeded from the anchor album/track and grows only through confirmed candidates and accepted releases.
3. **Exact alias matches auto-admit; owner matches only create a candidate.** An exact normalized alias match admits a release automatically. An exact normalized ℗ owner match alone creates a confirmation candidate rather than admitting the release. Fuzzy or contains matching is not used.
4. **Discovery has two evidence sources.** Spotify `label:` search over every raw alias and display string generates candidates, with the strict signature deciding acceptance. The persisted artist roster (all album and track artists credited on accepted releases) is polled through Get Artist's Albums, filtered to the same catalog window and the strict signature; the roster grows from accepted releases only.
5. **Unproven candidates are persisted with evidence and deduplicated.** A candidate stores the reported label string, normalized ℗ owners, trigger source (`owner`, `artist`, `search`), Spotify album and track ids, and the snapshot fields the confirmation table shows (album name, artists, release date, track name). Candidates are deduplicated by `(label_id, spotify_album_id)` and carry status `pending | accepted | rejected`. A rejected candidate stays rejected on rediscovery, and a decided candidate is immutable.
6. **Confirmation is an explicit API and table UI.** Candidates are listed, confirmed or rejected through explicit endpoints, with per-row and bulk actions in the SPA's evidence table; bulk actions issue the per-candidate request for each selected row. A decided candidate is immutable.
7. **This is a fresh start.** The schema is regenerated as one `V1` migration from the Exposed tables; there is no data migration or dedupe of existing labels.
8. **`label_copyright` is metadata only, never identity.** Copyright text is stored for display/search but never participates in label identity.
9. **MusicBrainz is deferred behind a seam with no MBID column.** It remains an optional future enrichment and does not shape the baseline schema or ports.

## Considered options

- **Keep fuzzy name and copyright-overlap matching** — rejected: it splits one label across normal spelling differences and merges unrelated labels sharing a distributor.
- **Admit on ℗ owner match alone** — rejected: many unrelated labels share a distributor or owner string; an owner match is evidence for a human decision, not proof of identity.
- **Strip legal suffixes and years during canonicalization** — rejected: labels appear with those tokens in Spotify data, and stripping them changes real display strings and collides distinct names.
- **Model discovery as a read-only preview without persistence** — rejected: rejected candidates must stay rejected, and evidence must survive between discovery and confirmation.
- **Add an MBID column now** — rejected: MusicBrainz is not part of the baseline; a seam is enough for future enrichment.

## Consequences

- Label identity changes only through explicit, auditable actions: confirming a candidate or accepting a release.
- Discovery can generate candidates from both search and the accepted artist roster without silently admitting unproven releases.
- The confirmation table becomes the place a user resolves identity ambiguity, using the candidate evidence.
- Existing label data starts fresh on the regenerated `V1` schema; no compatibility shim is carried.
- Future enrichment sources integrate behind a port without schema churn.

## References

- [Issue #143](https://github.com/luiznaac/label-follower/issues/143)
- Parent spec: [issue #142](https://github.com/luiznaac/label-follower/issues/142)
