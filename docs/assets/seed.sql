-- Acceptance seed (docs/runbooks/acceptance.md). Idempotent: the API's ready probe re-applies it
-- on every poll. Every insert is guarded with NOT EXISTS, and a candidate that was already decided
-- stays decided (the candidate row is never reset).
--
-- Fixtures mirror the Spotify stub's catalog (scripts/spotify-stub.mjs):
--   - Monstercat carries its raw display name, normalized alias/owner keys and copyright text, and
--     one recorded-but-undelivered track (CAMON2300001). Consolidation treats a recorded track as
--     new until it is delivered to a playlist, so the orphan resurfaces alongside the stub's second
--     Monstercat release into the label's first playlist (the partial-failure / resume journey).
--   - Fixture Label carries the same signature pieces and its recorded orphan (USFIX2300001), plus
--     four pending candidates in deterministic id order:
--       1. Fixture Label Vault  -> confirm adds the "Fixture Label Vault" alias, unlocking the Vault
--                                   release appended to the existing label playlist (append-on-new).
--       2. Arcane Music         -> confirm adds the "Arcane Music" alias, unlocking the Arcane release
--                                   whose add hits the armed playlist-gone one-shot (404 recovery).
--       3. Fixture Label Encore -> confirmed on the Browser candidate table to unlock the Encore
--                                   release for the failed-row / resume journey.
--       4. Reject Label         -> rejected in bulk on the Browser candidate table.
--   - The HTTP follow journey follows the separate NCS label (created by the follow endpoint, not
--     seeded), so the journeys do not cannibalise each other; its tracks stay unrecorded until the
--     first consolidation delivers them. The Browser follow journey follows the separate Follow
--     Fixture label, consolidated last in the two-tab conflict journey.

INSERT INTO label (canonical_name, display_name, created_at)
SELECT 'monstercat', 'Monstercat', NOW(6) FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM label WHERE canonical_name = 'monstercat');

INSERT INTO label (canonical_name, display_name, created_at)
SELECT 'fixture label', 'Fixture Label', NOW(6) FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM label WHERE canonical_name = 'fixture label');

INSERT INTO label_alias (label_id, alias_text, alias_key, created_at)
SELECT l.id, 'Monstercat', 'monstercat', NOW(6)
FROM label l
WHERE l.canonical_name = 'monstercat'
  AND NOT EXISTS (SELECT 1 FROM label_alias a WHERE a.alias_key = 'monstercat');

INSERT INTO label_alias (label_id, alias_text, alias_key, created_at)
SELECT l.id, 'Fixture Label', 'fixture label', NOW(6)
FROM label l
WHERE l.canonical_name = 'fixture label'
  AND NOT EXISTS (SELECT 1 FROM label_alias a WHERE a.alias_key = 'fixture label');

INSERT INTO label_owner (label_id, owner_key, created_at)
SELECT l.id, 'monstercat', NOW(6)
FROM label l
WHERE l.canonical_name = 'monstercat'
  AND NOT EXISTS (
    SELECT 1 FROM label_owner o WHERE o.label_id = l.id AND o.owner_key = 'monstercat'
  );

INSERT INTO label_owner (label_id, owner_key, created_at)
SELECT l.id, 'fixture label', NOW(6)
FROM label l
WHERE l.canonical_name = 'fixture label'
  AND NOT EXISTS (
    SELECT 1 FROM label_owner o WHERE o.label_id = l.id AND o.owner_key = 'fixture label'
  );

INSERT INTO label_copyright (label_id, copyright_text, created_at)
SELECT l.id, '2023 Monstercat', NOW(6)
FROM label l
WHERE l.canonical_name = 'monstercat'
  AND NOT EXISTS (
    SELECT 1 FROM label_copyright c WHERE c.label_id = l.id AND c.copyright_text = '2023 Monstercat'
  );

INSERT INTO label_copyright (label_id, copyright_text, created_at)
SELECT l.id, '2023 Fixture Label', NOW(6)
FROM label l
WHERE l.canonical_name = 'fixture label'
  AND NOT EXISTS (
    SELECT 1 FROM label_copyright c WHERE c.label_id = l.id AND c.copyright_text = '2023 Fixture Label'
  );

INSERT INTO track (spotify_id, isrc, `name`, created_at)
SELECT 'trk-mon-1', 'CAMON2300001', 'Monstercat Instinct One', NOW(6) FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM track WHERE isrc = 'CAMON2300001');

INSERT INTO track (spotify_id, isrc, `name`, created_at)
SELECT 'trk-fixture-1', 'USFIX2300001', 'Fixture Label Known Track', NOW(6) FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM track WHERE isrc = 'USFIX2300001');

INSERT INTO label_track (label_id, track_id, created_at)
SELECT l.id, t.id, NOW(6)
FROM label l, track t
WHERE l.canonical_name = 'monstercat'
  AND t.isrc = 'CAMON2300001'
  AND NOT EXISTS (
    SELECT 1 FROM label_track lt WHERE lt.label_id = l.id AND lt.track_id = t.id
  );

INSERT INTO label_track (label_id, track_id, created_at)
SELECT l.id, t.id, NOW(6)
FROM label l, track t
WHERE l.canonical_name = 'fixture label'
  AND t.isrc = 'USFIX2300001'
  AND NOT EXISTS (
    SELECT 1 FROM label_track lt WHERE lt.label_id = l.id AND lt.track_id = t.id
  );

INSERT INTO label_candidate (
  label_id, spotify_album_id, spotify_track_id, album_name, track_name, artists, release_date,
  reported_label, trigger_source, status, created_at, updated_at
)
SELECT l.id, 'album-fixture-3', 'trk-fixture-3', 'Fixture Label Vault Vol. 1',
  'Fixture Label Vault Track', 'Fixture Label Vault Artist', '2023-11-01', 'Fixture Label Vault',
  'owner', 'pending', NOW(6), NOW(6)
FROM label l
WHERE l.canonical_name = 'fixture label'
  AND NOT EXISTS (
    SELECT 1 FROM label_candidate c
    WHERE c.label_id = l.id AND c.spotify_album_id = 'album-fixture-3'
  );

INSERT INTO label_candidate (
  label_id, spotify_album_id, spotify_track_id, album_name, track_name, artists, release_date,
  reported_label, trigger_source, status, created_at, updated_at
)
SELECT l.id, 'album-arcane-1', 'trk-arcane-1', 'Arcane Single', 'Arcane Track', 'Arcane Artist',
  '2023-12-01', 'Arcane Music', 'owner', 'pending', NOW(6), NOW(6)
FROM label l
WHERE l.canonical_name = 'fixture label'
  AND NOT EXISTS (
    SELECT 1 FROM label_candidate c
    WHERE c.label_id = l.id AND c.spotify_album_id = 'album-arcane-1'
  );

INSERT INTO label_candidate_owner (candidate_id, owner_key, created_at)
SELECT c.id, 'fixture label', NOW(6)
FROM label_candidate c
JOIN label l ON l.id = c.label_id
WHERE l.canonical_name = 'fixture label'
  AND c.spotify_album_id = 'album-fixture-3'
  AND NOT EXISTS (
    SELECT 1 FROM label_candidate_owner o
    WHERE o.candidate_id = c.id AND o.owner_key = 'fixture label'
  );

INSERT INTO label_candidate (
  label_id, spotify_album_id, spotify_track_id, album_name, track_name, artists, release_date,
  reported_label, trigger_source, status, created_at, updated_at
)
SELECT l.id, 'album-fixture-4', 'trk-fixture-4', 'Fixture Label Encore Vol. 1',
  'Fixture Label Encore Track', 'Fixture Label Encore Artist', '2024-01-05',
  'Fixture Label Encore', 'owner', 'pending', NOW(6), NOW(6)
FROM label l
WHERE l.canonical_name = 'fixture label'
  AND NOT EXISTS (
    SELECT 1 FROM label_candidate c
    WHERE c.label_id = l.id AND c.spotify_album_id = 'album-fixture-4'
  );

INSERT INTO label_candidate (
  label_id, spotify_album_id, spotify_track_id, album_name, track_name, artists, release_date,
  reported_label, trigger_source, status, created_at, updated_at
)
SELECT l.id, 'album-reject-1', 'trk-reject-1', 'Reject Single', 'Reject Track', 'Reject Artist',
  '2024-02-01', 'Reject Label', 'owner', 'pending', NOW(6), NOW(6)
FROM label l
WHERE l.canonical_name = 'fixture label'
  AND NOT EXISTS (
    SELECT 1 FROM label_candidate c
    WHERE c.label_id = l.id AND c.spotify_album_id = 'album-reject-1'
  );

INSERT INTO label_candidate_owner (candidate_id, owner_key, created_at)
SELECT c.id, 'fixture label', NOW(6)
FROM label_candidate c
JOIN label l ON l.id = c.label_id
WHERE l.canonical_name = 'fixture label'
  AND c.spotify_album_id = 'album-arcane-1'
  AND NOT EXISTS (
    SELECT 1 FROM label_candidate_owner o
    WHERE o.candidate_id = c.id AND o.owner_key = 'fixture label'
  );

INSERT INTO label_candidate_owner (candidate_id, owner_key, created_at)
SELECT c.id, 'fixture label', NOW(6)
FROM label_candidate c
JOIN label l ON l.id = c.label_id
WHERE l.canonical_name = 'fixture label'
  AND c.spotify_album_id = 'album-fixture-4'
  AND NOT EXISTS (
    SELECT 1 FROM label_candidate_owner o
    WHERE o.candidate_id = c.id AND o.owner_key = 'fixture label'
  );

INSERT INTO label_candidate_owner (candidate_id, owner_key, created_at)
SELECT c.id, 'fixture label', NOW(6)
FROM label_candidate c
JOIN label l ON l.id = c.label_id
WHERE l.canonical_name = 'fixture label'
  AND c.spotify_album_id = 'album-reject-1'
  AND NOT EXISTS (
    SELECT 1 FROM label_candidate_owner o
    WHERE o.candidate_id = c.id AND o.owner_key = 'fixture label'
  );
