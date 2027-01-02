# Delivery is the new-track predicate, each label owns one persistent playlist, and following starts from a track

label-follower treated a recorded track as already handled: discovering recent releases recorded them as known, and **Consolidate** only diffed against the recorded catalog. A track recorded without ever reaching a playlist was therefore silently consumed — a consolidated run could report **Nada novo** while no playlist existed. Entering an ISRC on **Explorar selo** registered nothing at all, the catalog and discover sections suggested a workflow the app could not complete, and in the live database one followed label held 13 recorded tracks and 0 playlists. This record makes delivery — inclusion in a playlist label-follower built — the predicate for a new track, gives each followed label one persistent playlist, and replaces exploration with following a label from a track.

Status: accepted on 2027-01-02.

## Decision

1. **Delivery is the new-track predicate.** A track is a **New track** while its ISRC is absent from the added tracks of every playlist run label-follower built for that label (`playlist_run_track` with `added = true` across the label's runs). The recorded catalog (`label_track`) is a cache only, never the delivery record. Existing recorded orphan tracks resurface automatically on the first consolidation with no data migration.
2. **A followed label owns one persistent Label playlist.** The label record stores a nullable Spotify playlist id (the migration adds `label.spotify_playlist_id`, guarded by the schema test). The first consolidation with new tracks creates the playlist named after the label's display name — no timestamp prefix — and stores its id; later runs append only undelivered tracks to that same playlist. Creation is lazy: a label with no new tracks leaves its playlist untouched and never creates an empty one.
3. **A missing label playlist is recreated fresh on 404.** A 404 reading or appending to the label playlist clears the stored id, marks the open run failed, creates a fresh playlist, and continues the run with the newly discovered tracks only; already-delivered tracks stay delivered and are not re-added. Other playlist failures keep the existing failed-stage outcome semantics (`playlist_read`, `playlist_add`, `playlist_create`).
4. **Playlist runs remain the resume store, and their track rows are the delivery ledger.** At most one open run per label is kept for interruption recovery; creating a run reuses the label's persistent playlist instead of creating a new one, and resuming reads the label playlist and adds only missing tracks. The consolidation outcome keeps its shape: `newTrackCount` counts tracks delivered by the run and `playlistId` is the label playlist.
5. **Following a label starts from a track.** The **Seguir** screen (`/follow`, heading **Seguir um selo**) resolves an ISRC or a Spotify track link (`open.spotify.com/track/...` including locale and share parameters, or `spotify:track:...`) to a read-only preview of the track and the **Label signature**; confirming registers the followed label with its signature only — no tracks, no candidates, no playlist — and re-following is an idempotent additive signature merge. `GET /label/resolve`, `POST /label/follow` and `GET /label/followed` replace the retired `GET /introspect/fromTrack/{isrc}`, `POST /introspect/newTracks/{isrc}` and `GET /track/{isrc}` endpoints and their wire types.
6. **The wire contract stays hand-mirrored camelCase DTOs.** `frontend/src/api/types.ts` mirrors the follow DTOs in the same commit; there is no codegen.

## Considered options

- **Keep the recorded catalog as the "already known" set** — rejected: a recorded track that never reached a playlist was consumed silently, and prior exploration work was lost from every playlist.
- **Create a dated playlist on every consolidation run** — rejected: playlists accumulate per label, the same tracks are re-added across runs, and "nothing new" cannot be reasoned about by delivery.
- **Migrate or backfill existing orphan tracks** — rejected: the delivery predicate makes recorded orphans eligible again on the next run, so no migration is needed.
- **Add a separate delivered-tracks table** — rejected: the playlist run track rows already record `added` per track and are the delivery ledger; a second record would drift from the playlist runs.
- **Keep the Explorer catalog/discover workflow alongside following** — rejected: it suggested recording tracks without delivering them; following stores only the signature so the label's tracks stay new until consolidation.
- **Restore a deleted playlist's full history** — rejected: once a playlist is gone its members are unknown; recreating with the newly discovered tracks keeps consolidation unblocked without re-adding delivered tracks.

## Consequences

- Recorded-but-never-delivered tracks surface into the label's first playlist on the next consolidation, with no migration of existing data.
- Each followed label has at most one playlist at a time; multiple playlists per label, user-editable names and playlist folders stay out of scope.
- A manually deleted label playlist is recreated with only the newly discovered tracks; the earlier tracks stay delivered and are not re-added.
- The old catalog, discover and single-track endpoints and wire types are retired; the SPA navigates to `/follow`, and the offline acceptance manifest and runbook exercise the follow and persistent-playlist journeys.

## References

- Parent spec: [issue #204](https://github.com/luiznaac/label-follower/issues/204)
- Delivery and persistent playlist: [issue #206](https://github.com/luiznaac/label-follower/issues/206)
- Follow screen and retired endpoints: [issue #207](https://github.com/luiznaac/label-follower/issues/207)
- Acceptance coverage and docs: [issue #208](https://github.com/luiznaac/label-follower/issues/208)
