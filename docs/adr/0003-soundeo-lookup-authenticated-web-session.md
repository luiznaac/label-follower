# Soundeo lookup goes through an authenticated web session

label-follower needs to decide whether a Spotify track exists in Soundeo's catalog. Soundeo has no public API, its search results are only visible to a logged-in visitor, and a lookup failure cannot be told apart from a genuine miss. This record fixes how the lookup authenticates, queries and paces Soundeo, what the matching rule is, and why an undecidable lookup stays unresolved instead of becoming "not in Soundeo".

Status: accepted on 2027-01-02.

## Decision

1. **The lookup uses an authenticated Soundeo web session.** `SOUNDEO_EMAIL` and `SOUNDEO_PASSWORD` are read from the environment with no defaults. The adapter logs in through Soundeo's login form (collecting its hidden form fields), keeps the `snd` session cookie across searches, and re-logs in once on session loss. Missing or rejected credentials, or a session that cannot be established, fail the whole **Soundeo check run** loudly with `soundeo_unavailable` before any track is touched.
2. **The robots.txt `/search` disallow is knowingly crossed for a single-user, human-paced lookup.** The adapter reads Soundeo's search-results page at about one request per second, page 1 only, with no crawling, mirroring, downloads, purchases or account management.
3. **Each track is queried per artist in turn until a match is found.** The query is `<base title> <artist>`, and the first matching row in Soundeo's relevance order is the **Soundeo match** and its track page URL is kept. A confirmed miss is reported only after every artist query returned no matching row; hitting the first result page only keeps the lookup bounded.
4. **Matching is normalized base title plus at least one shared artist.** Case, punctuation and diacritics are ignored, `feat.` credits are stripped, every parenthetical or bracket version suffix is removed to the base title, and a row's "Artists - Title (Mix)" line is split into comma-separated artists. A row matches when its normalized base title equals the track's and at least one normalized artist is shared.
5. **A per-track lookup failure is unresolved, never not-in-Soundeo.** A transport failure, an unexpected status, an unparseable page or a lost session leaves the track in the **Source playlist** as an **Unresolved track** with a bounded reason, while the rest of the run continues. Only credentials and login are run-level failures.
6. **The base URI is overridable for offline testing.** `SOUNDEO_BASE_URI` (default `https://soundeo.com`) points the adapter at the in-repo Soundeo stub during integration tests and offline acceptance.

## Considered options

- **Use a public Soundeo API** — rejected: Soundeo exposes no public catalog API.
- **Treat a failed lookup as "not in Soundeo"** — rejected: a transport or parse failure would silently route a matched track to the not-in-Soundeo destination; an unresolved track that stays in the source can be retried.
- **Bulk crawl or mirror Soundeo** — rejected: out of scope for a single-user human-paced playlist triage and hostile to the service.
- **Match on raw title strings or fuzzy similarity** — rejected: Spotify titles and Soundeo rows differ in version suffixes, `feat.` credits and artist ordering; the normalized base-title plus shared-artist rule is deterministic and testable.
- **Query only the first artist** — rejected: co-artist ordering differs between Spotify and Soundeo and would cause false misses; trying each artist in turn costs a bounded number of requests.

## Consequences

- Soundeo credentials are required for a **Soundeo check** and fail it before any playlist is touched when missing or rejected; they live only in the environment.
- A per-track failure surfaces in the amber unresolved tray with its reason and is retried by running the check again while the track stays in the source.
- The matching rule is pure and unit-tested; the adapter is exercised against a local stub through `SOUNDEO_BASE_URI`.
- The lookup's posture is documented as a limitation: single-user, human-paced authenticated-session scraping of search-result pages.

## References

- Parent spec: [issue #195](https://github.com/luiznaac/label-follower/issues/195)
- Offline acceptance coverage: [issue #200](https://github.com/luiznaac/label-follower/issues/200)
- [Soundeo runbook](../runbooks/soundeo.md)
