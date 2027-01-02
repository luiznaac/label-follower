# Spotify app runbook

The third-party steps the Quickstart cannot perform: creating the Spotify app, registering the dev redirect URI and rotating the client secret. The commands themselves live in the README.

## Threat model

The accepted security posture for this single-user app:

- **Single-user, no-auth API scope.** label-follower is built for one operator and one connected Spotify account. The HTTP API has no authentication and no per-user isolation: anyone who can reach the API can read the label/track store, resolve and follow a label, trigger consolidation, and call the Spotify status, exchange and disconnect endpoints.
- **Unauthenticated exchange under a private-deployment expectation.** The browser returns the Spotify authorization `code` to the SPA, which posts it to `POST /auth/spotify/exchange`; the backend exchanges it server-side and keeps the refresh token. That exchange endpoint is unauthenticated. Deploy the API on loopback or a private network, or put authentication in front of it at the reverse proxy — never expose it to the public internet as-is.
- **Plaintext refresh token at rest.** The connected account's refresh token is persisted unencrypted in the `spotify_account` row in MySQL (access tokens stay in memory). Anyone with database access, a database volume or its backups can use the refresh token to act as that Spotify account. This is an accepted risk for single-user self-hosting; protect the database and its backups accordingly.
- **Public client ID.** The app's client ID is public and committed in `backend/src/main/resources/application.properties` — it is not a secret. The client secret is the only secret and lives in the environment (local `.env` or the deployment's secret store), never in the repo.
- **Secret redaction.** Logs and telemetry redact token, `Authorization`/`Cookie` and OAuth-code attributes, and the log call sites emit only bounded event attributes — never headers, bodies or tokens. See the [observability contract](../../backend/docs/observability.md) §4.

## Credentials

- The app's **client ID** is public and lives in `backend/src/main/resources/application.properties` (`spotify.clientId`).
- The matching **client secret** is supplied as the `SPOTIFY_CLIENT_SECRET` environment variable. Locally it comes from the gitignored `.env` (copy `.env.example`); the full-stack compose file requires it.
- Live Spotify rejects an invalid client secret, so live development needs a real value. The offline acceptance stub accepts a dev-only fixture (`dev-spotify-client-secret`); see the [acceptance runbook](acceptance.md).

## Redirect URI

Spotify matches the redirect URI exactly and rejects `http://localhost`.

1. Open the Spotify Developer Dashboard → the label-follower app → Settings → Redirect URIs.
2. Add `http://127.0.0.1:8123/callback`.
3. Save.

The Vite dev server binds `127.0.0.1` on port `8123` with `strictPort: true`, so the served origin cannot drift away from the registered URI.

## Login flow

The Consolidate screen sends the browser to Spotify's consent screen. The `code` comes back to `/callback`, is exchanged server-side, and the backend keeps the login used for playlist creation. The browser never stores a token.

## Rotating the secret

1. Reset the client secret in the Spotify dashboard.
2. Update the `SPOTIFY_CLIENT_SECRET` value in `.env` locally, or in the deployment's secret store.
3. Restart the backend.

## Reference

- [Spotify app documentation](https://developer.spotify.com/documentation/web-api/concepts/apps)
