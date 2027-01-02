// Kicks off the browser redirect to Spotify's consent screen. The authorization code that
// comes back is exchanged server-side (see api/queries.ts useExchangeSpotifyCode /
// AuthController.kt on the backend) — the backend holds the resulting refresh token and stays
// authenticated permanently, so this file no longer stores or refreshes any token itself.
// Same registered redirect URI as before this change (the Spotify app runbook,
// docs/runbooks/spotify-app.md, still applies).
//
// `VITE_SPOTIFY_AUTHORIZE_URL` overrides the consent endpoint, so an offline acceptance run
// points the real "Conectar Spotify" button at the in-repo stub (docs/runbooks/acceptance.md)
// instead of the live service.

const CLIENT_ID = import.meta.env.VITE_SPOTIFY_CLIENT_ID ?? "5a5af3ea4d104213872ebff79136fcda";
const DEFAULT_AUTHORIZE_URL = "https://accounts.spotify.com/authorize";

export const SCOPES =
  "playlist-modify-public playlist-modify-private playlist-read-private playlist-read-collaborative";

export function spotifyAuthorizeUrl(): string {
  return import.meta.env.VITE_SPOTIFY_AUTHORIZE_URL ?? DEFAULT_AUTHORIZE_URL;
}

export function spotifyRedirectUri(): string {
  return (
    import.meta.env.VITE_SPOTIFY_REDIRECT_URI ??
    `${window.location.origin}${import.meta.env.BASE_URL}callback`
  );
}

interface AuthorizeRequest {
  authorizeUrl: string;
  clientId: string;
  redirectUri: string;
  scopes: string;
}

/** The consent-screen URL; pure so the wiring can be tested without a browser. */
export function buildAuthorizeUrl({
  authorizeUrl,
  clientId,
  redirectUri,
  scopes,
}: AuthorizeRequest): string {
  const params = new URLSearchParams({
    client_id: clientId,
    response_type: "code",
    redirect_uri: redirectUri,
    scope: scopes,
  });
  return `${authorizeUrl}?${params.toString()}`;
}

/** Redirect to the consent screen (Spotify, or the acceptance stub via the env override). */
export function beginSpotifyLogin(): void {
  window.location.assign(
    buildAuthorizeUrl({
      authorizeUrl: spotifyAuthorizeUrl(),
      clientId: CLIENT_ID,
      redirectUri: spotifyRedirectUri(),
      scopes: SCOPES,
    }),
  );
}
