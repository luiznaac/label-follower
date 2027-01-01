# Consolidation is externally orchestrated and playlist runs are resumable

Consolidation (`POST /consolidate`) is a synchronous, HTTP-free usecase: the controller extracts the request and calls straight into the `Consolidator`, which introspects every followed label and builds one Spotify playlist per label from that label's new tracks. The alternative — an in-process scheduler/job/queue owning background consolidation, async endpoints and a durable run-history table — would duplicate orchestration that chameidor already owns and add a second lifecycle to a single-user service. Meanwhile a failed playlist build or a missing Spotify login currently loses newly discovered tracks permanently, because tracks are recorded before the playlist exists and one failing label aborts the rest of the run. This record fixes the orchestration boundary and the minimum resumability contract that makes a retried `POST /consolidate` safe.

Status: accepted on 2026-12-31.

## Decision

1. **Consolidation stays synchronous and HTTP-free inside the backend.** The usecase is triggered by `POST /consolidate`; it has no scheduler, job runner or queue seam of its own, no async endpoint, no polling surface, and no durable run-history/outcome table. The HTTP per-label outcome contract is the orchestration contract.
2. **chameidor is the external orchestrator.** It calls `POST /consolidate` over HTTP and reads the per-label outcomes as the orchestration contract, deciding from the result whether to retry. Retry is a subsequent `POST /consolidate`, never an internal retry.
3. **Per-label playlist building is idempotent and resumable through a minimal playlist-progress store.** A label's build is keyed by a server-minted playlist run key, with one playlist per label. A label with new tracks looks up its open run: if one exists it resumes that run and its Spotify playlist, reading the playlist as the truth and adding only missing tracks; otherwise it creates a new run and playlist. Newly discovered tracks append to the open run.
4. **Recording and completion commit together after the playlist is written.** `TrackRecorder.record` and marking the run complete happen in one DB transaction through the unit-of-work port. A playlist failure therefore never marks tracks known, and a recording failure leaves the run open for the next attempt to reconcile without adding duplicate tracks.
5. **At most one open run per label, protected by an in-flight claim.** Overlapping in-flight work on a label fails the request fast at the top level with a `409 conflict` rather than racing; a stale claim is reclaimable as crash recovery.
6. **Continue-on-error with no internal retry.** Any failure in a label's steps fails only that label and reports its stage and bounded error in the outcome; the remaining labels still consolidate.
7. **Future background features add their own run store additively.** This run store serves per-label playlist builds only; a later background feature must not stretch it into a general job table.

## Considered options

- **Add a backend scheduler/job/queue and durable run history** — rejected: it duplicates chameidor's orchestration role, invents a second lifecycle for a single-user service, and turns a simple retry into a new background API surface.
- **Keep the current record-before-playlist flow and rely on manual repair** — rejected: a failed playlist or missing login loses tracks permanently, and one failing label aborts the rest.
- **Retry internally within a request** — rejected: it hides failure, can duplicate playlist writes, and conflicts with the external orchestrator's retry contract.
- **Allow overlapping runs per label** — rejected: concurrent requests race the same Spotify playlist and progress rows; the in-flight claim makes the collision explicit.

## Consequences

- A retried `POST /consolidate` resumes or starts per-label work without duplicate playlists or lost tracks; a completed run becomes the durable playlist record.
- The HTTP response carries per-label outcomes and stages, so the SPA and the external orchestrator act on structured results rather than a top-level error.
- The store grows by one minimal playlist-progress pair; future background features own their own stores.
- A crash mid-run leaves a stale claim that the next request reclaims; the Spotify playlist read reconciles actual state before adding tracks.
- Overlapping runs fail fast at the top level rather than racing the same label.

## References

- [Issue #143](https://github.com/luiznaac/label-follower/issues/143)
- Parent spec: [issue #142](https://github.com/luiznaac/label-follower/issues/142)
