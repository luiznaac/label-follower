-- Acceptance seed (docs/runbooks/acceptance.md). Idempotent: the API's ready probe re-applies it
-- on every poll. It marks one Monstercat track as already known, so a consolidate run finds the
-- stub's *second* Monstercat release as new and exercises the playlist-creation path — the
-- explorer journey uses the separate NCS label, so the two journeys do not cannibalise each other.
--
-- Metadata mirrors the Spotify stub's fixtures (scripts/spotify-stub.mjs): album labels and
-- copyrights are already in the cleaned shape SpotifyAlbum.toLabel() produces.

INSERT INTO label (canonical_name, created_at)
SELECT 'Monstercat', NOW(6) FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM label WHERE canonical_name = 'Monstercat');

INSERT INTO label_copyright (label_id, copyright_text, created_at)
SELECT l.id, 'Monstercat', NOW(6)
FROM label l
WHERE l.canonical_name = 'Monstercat'
  AND NOT EXISTS (
    SELECT 1 FROM label_copyright c WHERE c.label_id = l.id AND c.copyright_text = 'Monstercat'
  );

INSERT INTO track (spotify_id, isrc, `name`, created_at)
SELECT 'trk-mon-1', 'CAMON2300001', 'Monstercat Instinct One', NOW(6) FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM track WHERE isrc = 'CAMON2300001');

INSERT INTO label_track (label_id, track_id, created_at)
SELECT l.id, t.id, NOW(6)
FROM label l, track t
WHERE l.canonical_name = 'Monstercat'
  AND t.isrc = 'CAMON2300001'
  AND NOT EXISTS (
    SELECT 1 FROM label_track lt WHERE lt.label_id = l.id AND lt.track_id = t.id
  );
