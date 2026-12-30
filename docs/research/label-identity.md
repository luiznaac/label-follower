---
source: ISO 3901:2019; IFPI ISRC Handbook 4th ed. 2021; IFPI Bulletin 2009/03; IFPI GRid Standard v2.2; ISNI; DDEX; GS1; Spotify Web API docs; MusicBrainz, Discogs and Wikidata docs; community sources below
branch: research/label-identity
date: 2026-12-29
---

# Label identity beyond the name

Research note for [issue #135](https://github.com/luiznaac/label-follower/issues/135) (wayfinder research ticket under the map [#126](https://github.com/luiznaac/label-follower/issues/126)), answering whether a record label can be identified by any metadata other than its name (ISRC, other identifiers, Spotify metadata, external sources).

## Short answer

No identifier in Spotify track or album metadata deterministically resolves a label. ISRC, ISWC, GRid and UPC/EAN do not encode label identity; ISNI and DDEX DPID identify parties or endpoints but are absent from Spotify metadata; Spotify exposes only free-text `label` and `copyrights` fields. The strongest Spotify-only key is a normalized label string, optionally corroborated by normalized ℗ owner/licensee text from `copyrights`, and that remains a heuristic cluster key rather than a stable identifier.

## ISRC and identifier systems

- An ISRC's 5-character prefix (country + 3-character registrant) is allocated to the Registrant — the recording owner or exclusive licensee, or an ISRC Manager, typically the original producer — not to a label identity. The Handbook warns that prefix characters "cannot be assumed to identify a current rights owner"; rights can change hands while the ISRC stays fixed. IFPI ISRC Handbook 4th ed. 2021 §3.3.1, §4.6; ISO 3901:2019 §3.4, §4.2.
- Distributors/aggregators can be approved ISRC Managers using Standing Registrant Codes for small-producer clients (§4.2), so one registrant code can span many labels and one label can hold several codes. IFPI Bulletin 2009/03 §4.2; [IFPI ISRC Managers](https://isrc.ifpi.org/get-isrc/isrc-managers); [OpenMusE — Cracking the International Standard Recording Code](https://www.openmuse.eu/cracking-the-international-standard-recording-code/) (Fabio Vieira, 2024-10-16); [Sonovault — ISRC registrant codes](https://sonovault.now/isrc-registrant-codes) (Christiaan Maks, 2026-08-05).
- There is no authoritative public registrant-code-to-label registry: ISRC agencies keep prefix registers unpublished. The [IFPI International ISRC Database](https://isrcsearch.ifpi.org/) is a recording/release lookup searchable by code (with CSV export of selected records), i.e. a recording database, not a stable or exportable registrant map. [IFPI Agency Guidelines](https://isrc.ifpi.org/images/downloads/Bulletin_2015-02-ISRC_Agency_Guidelines-Process_for_ISRC_Registrant_Application.pdf) §3; [IFPI FAQ](https://isrc.ifpi.org/faqs) #22/#29.
- ISWC identifies the musical work/composition, explicitly not recordings, products, or rights owners/labels. [ISWC](https://www.iswc.org/iswc); [CISAC ISWC](https://www.iswc.org/cmos).
- GRid's Issuer Code identifies only "the original Issuer" (copyright owner/exclusive licensee, label or distributor/aggregator); no GRid element has independent meaning; Issuer Codes live in an authority database with no open public label lookup. [IFPI GRid Standard v2.2](https://www.ifpi.org/wp-content/uploads/2022/10/GRid_Standard_v2_2.pdf) §4.6, §7, Annex A.3–A.4.
- UPC/EAN (GTIN) resolves externally via [GS1 Verified by GS1](https://www.gs1.org/services/verified-by-gs1) (free, up to 30 queries/day) to the company that licensed the GS1 Company Prefix — which may be a brand owner, holding company, distributor, or one-off key holder — and does not guarantee the imprint or current label. [GS1 support: which company assigned a GTIN](https://support.gs1.org/support/solutions/articles/43000734115-how-can-i-know-which-company-assigned-a-gs1-gtin-to-a-product-); [GS1 brand-owner terminology](https://ref.gs1.org/architecture/findings/brand-owner-terminology/).
- ISNI identifies parties including organizations/labels (MusicBrainz stores label ISNIs; [ISNI Linked Data](https://isni.org/page/linked-data/) has CC0 dumps plus an SRU API; [MusicBrainz ISNI](https://musicbrainz.org/doc/ISNI)), and DDEX DPID identifies DDEX messaging endpoints (registry lookup/XML export needs a DPID holder login token; [DDEX DPID Registry](https://kb.ddex.net/reference-material/dpid-registry/); [DDEX identifiers guidance](https://kb.ddex.net/implementing-each-standard/best-practices-for-all-ddex-standards/guidance-on-identifiers,-iso-codes-lists-and-dates/identifiers-for-resources-and-releases-and-parties/)). Neither identifier appears in Spotify track or album metadata.

## Spotify Web API

- No label entity, `spotify:label:` URI/ID, endpoint, or search type exists: the URI/ID concepts list resources but none for labels; Album/Track/Artist schemas contain no label object or ID; Search `type` excludes label. [Spotify URIs and IDs](https://developer.spotify.com/documentation/web-api/concepts/spotify-uris-ids); [Get Album](https://developer.spotify.com/documentation/web-api/reference/get-an-album); [Search](https://developer.spotify.com/documentation/web-api/reference/search). No explicit statement was found that label identity is unsupported, but Spotify staff pointed to the album `label` string plus a `label:` query filter ([spotify/web-api#601](https://github.com/spotify/web-api/issues/601)).
- Album objects expose only `label: string` (Required and Deprecated; removed in the February 2026 changelog, restored on the Personal tier in the December 2026 changelog) and `copyrights: [{text, type}]` (Required; type `C` or `P`); neither exists on simplified albums embedded in Track/Search responses. [Get Album](https://developer.spotify.com/documentation/web-api/reference/get-an-album); [Get Track](https://developer.spotify.com/documentation/web-api/reference/get-track); [February 2026 changelog](https://developer.spotify.com/documentation/web-api/references/changes/february-2026); [December 2026 changelog](https://developer.spotify.com/documentation/web-api/references/changes/december-2026).
- Real `label` strings are free text: plain imprints, slash-combined names, artist/self-released names, and license wording such as "... under exclusive license to Interscope Records". Copyright lines carry ©/℗ or `(C)`/`(P)`, year, owner, and license/distribution wording. [spotify/web-api#84](https://github.com/spotify/web-api/issues/84); [example Spotify metadata dump](https://gist.github.com/LarsFlieger/0ecfddd1d4a29568862722ed39c72da6).
- Search `label:` is undocumented today (the documented field-filter list omits it) and matching is fuzzy/tokenized rather than exact: community reports show multi-word or quoted labels returning empty or token-aggregated results. Documented search limits are `limit` 1–10 and `offset + limit <= 1000`. [Search reference](https://developer.spotify.com/documentation/web-api/reference/search); [Search by label does not work anymore](https://community.spotify.com/t5/Spotify-for-Developers/Search-by-label-does-not-work-anymore/td-p/5626226); [Search for albums with label via API](https://community.spotify.com/t5/Spotify-for-Developers/Search-for-albums-with-label-via-API/td-p/5375220).
- Label is per full album: tracks on one album ID share it, but reissues and regional releases are separate album objects with independent strings; the same label can also appear under different strings, so normalize before comparing.
- Bottom line for Spotify: the API provides no stable label identity key. The strongest Spotify-only key is a normalized `label` string (casefold, NFKC/Unicode normalization, whitespace collapse), optionally corroborated by normalized ℗ owner/licensee text from `copyrights`; this is a heuristic cluster key, not an ID.

## External knowledge bases

- MusicBrainz has a Label entity with a permanent UUID MBID (which redirects on merge) and properties including name, aliases, type, area, label code, IPI, ISNI, start/end dates, annotation, and disambiguation comment. [MusicBrainz Label](https://musicbrainz.org/doc/Label); [MusicBrainz Identifier](https://musicbrainz.org/doc/MusicBrainz_Identifier).
- Releases link to label entities through label info (zero or more labels, optional catalog number); `inc=labels` on `/ws/2/release/<MBID>` and `/ws/2/release?label=<MBID>` browse are documented join paths. [MusicBrainz Release](https://musicbrainz.org/doc/Release); [MusicBrainz API](https://musicbrainz.org/doc/MusicBrainz_API); [MusicBrainz API Search](https://musicbrainz.org/doc/MusicBrainz_API/Search).
- On a release the "label" value is a reference to a label entity, not free text; identical names recur and are separated only by disambiguation comments, plus special entries `[no label]`/`[unknown]` (which mustn't be used). [MusicBrainz special-purpose label](https://musicbrainz.org/doc/Style/Unknown_and_untitled/Special_purpose_label).
- MusicBrainz label identity is genuinely fuzzy: MusicBrainz defines imprint versus record company versus holding company, renames create a new entity with a rename relationship, and its guidance warns that online services are inconsistent and unreliable at crediting labels, with sleeves "the only serious source for label information". [MusicBrainz Label](https://musicbrainz.org/doc/Label); [Release style guidelines](https://musicbrainz.org/doc/Style/Release); [How to Identify Labels](https://musicbrainz.org/doc/How_to_Identify_Labels).
- Discogs has a Label entity with a stable numeric ID (`/labels/{id}`, embedded in a release's `labels[]`); every API request needs auth and a unique User-Agent, limited to 60 req/min. Monthly dumps are CC0; other API data is restricted. [Discogs API](https://www.discogs.com/developers).
- Wikidata models record label as Q18127 with a stable QID and cross-links P966 (MusicBrainz label ID, 286k values in 2024), P1955 (Discogs label ID), and P213 (ISNI); WikiProject Music has no Spotify label identifier. [WikiProject Music](https://www.wikidata.org/wiki/Wikidata:WikiProject_Music); [P966](https://www.wikidata.org/wiki/Property:P966); [P1955](https://www.wikidata.org/wiki/Property:P1955).

## Community sources

- `author`: romd
  `venue`: discourse
  `date`: 2023-08-22
  `permalink`: https://community.spotify.com/t5/Spotify-for-Developers/Search-by-label-does-not-work-anymore/td-p/5626226
  Claim summary: multi-word quoted label searches such as `label:"lofi records"` returned empty while a single-token `label:"lofi"` worked, and later reports said label search became token-aggregated rather than exact.

- `author`: jday03
  `venue`: discourse
  `date`: 2022-04-28
  `permalink`: https://community.spotify.com/t5/Spotify-for-Developers/Search-for-albums-with-label-via-API/td-p/5375220
  Claim summary: a community answer confirmed that `label:"label name"` works in the Search API with quotes for spaces, although the filter is undocumented.

## Recommendation for #135

No identifier in Spotify track or album metadata deterministically resolves a label: ISRC, ISWC, GRid and UPC do not encode label identity; ISNI and DPID are external and absent from Spotify; and Spotify exposes only free-text `label` plus `copyrights`. Keep a normalized canonical label name as the primary key — the strongest Spotify-only key — and treat external authority IDs (for example a MusicBrainz label MBID) as optional nullable future enrichment rather than part of baseline identity. External lookup (MusicBrainz 1 req/s with no key; Discogs token plus 60 req/min and manual disambiguation) outweighs the benefit for a single-user app following a handful of labels.
