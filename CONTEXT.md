# label-follower domain glossary

The vocabulary label-follower uses for record labels, their releases and the playlist it builds from them. Glossary only — no implementation detail.

## Language

**Label**:
A record label whose releases the user follows on Spotify.
_Avoid_: publisher, imprint

**Label signature**:
A label's identity — its canonical key, display name, alias set, normalized ℗ owner set and accepted artist roster.
_Avoid_: identity, fingerprint

**Album**:
A Spotify release — album, single or compilation — carrying a release date and one or more tracks.
_Avoid_: record, discography

**Track**:
A single recording on an **Album**, identified by its ISRC.
_Avoid_: song, release (use **Album**)

**ISRC**:
International Standard Recording Code — the canonical compact 12-character uppercase code that identifies a track across services and is the lookup key for every discovery flow.
_Avoid_: id, code

**Catalog**:
The recent releases a label has put out, as Spotify reports them at lookup time.
_Avoid_: discography, backlog

**Catalog window**:
The recent interval of a label's catalog, half-open from its start up to the present, that discovery compares against.
_Avoid_: cutoff, date range

**Follow**:
To register a **Followed label** from a track — its ISRC or a Spotify track link — storing only its **Label signature**.
_Avoid_: subscribe, add label, import

**New track**:
A track in a label's catalog that label-follower has not yet delivered to the label's **Label playlist**; a recorded but undelivered track is still new.
_Avoid_: unreleased, discovery, known track

**Label playlist**:
The single persistent Spotify playlist a **Followed label** owns, named after the label.
_Avoid_: dated playlist, mix, playlist per run

**Consolidate**:
To deliver every followed label's **New track**s into its **Label playlist**.
_Avoid_: sync, aggregate, introspect

**Playlist run**:
One label's playlist delivery attempt, kept from its start so a retry can resume it.
_Avoid_: job, batch

**Consolidation outcome**:
One followed label's consolidation result — succeeded, nothing new, or failed at a named stage with a bounded error.
_Avoid_: result row, status report

**Candidate**:
An album surfaced by a label's discovery sources — an ℗ owner match, the accepted artist roster or a label search — whose label string did not prove the label signature, pending confirmation.
_Avoid_: match, suggestion

**Followed label**:
A label the user has registered with label-follower; consolidation walks this set.
_Avoid_: saved label, subscription

**Spotify login**:
The Spotify account authorization label-follower uses to create playlists on the user's behalf.
_Avoid_: session, token

**Error code**:
The bounded machine-readable string a failure carries across the API, telemetry and SPA, rendered as the ProblemDetails `code` extension so pages branch on it instead of free text.
_Avoid_: error message, status text

**Connected account**:
The single Spotify account label-follower currently acts on; disconnected when its credentials are rejected.
_Avoid_: session, token

**Soundeo lookup**:
Searching Soundeo's catalog for a track by its base title and artists to decide whether it has a **Soundeo match**.
_Avoid_: scrape, crawl

**Soundeo match**:
The first Soundeo search row matching a track on equal normalized base title and at least one shared normalized artist, identified by its Soundeo track page URL.
_Avoid_: search hit, result

**Soundeo check**:
The split of a Spotify playlist's tracks against the Soundeo catalog — matched tracks move to the in-Soundeo destination, confirmed misses to the not-in-Soundeo destination, unresolved tracks stay in the source.
_Avoid_: Soundeo sync, Soundeo scan

**Source playlist**:
The Spotify playlist a **Soundeo check** reads its tracks from.
_Avoid_: input playlist, pick playlist

**Destination playlist**:
One of the two Spotify playlists a **Soundeo check** moves tracks into — the in-Soundeo destination or the not-in-Soundeo destination.
_Avoid_: output playlist, target playlist

**Soundeo check run**:
One synchronous pass of a **Soundeo check** — claimed, persisted track by track, completed or failed, and read back as the latest run.
_Avoid_: Soundeo job, Soundeo batch

**Unresolved track**:
A source track the lookup could not decide or the move could not complete; it stays in the source with a bounded reason.
_Avoid_: failed track, skipped track
