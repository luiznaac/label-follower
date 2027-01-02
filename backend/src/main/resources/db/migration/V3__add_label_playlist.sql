-- Adds the label's persistent Spotify playlist reference. Nullable so existing rows are preserved.

ALTER TABLE label ADD spotify_playlist_id VARCHAR(64) NULL;
