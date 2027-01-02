# Soundeo runbook

The manual setup and accepted posture for the Soundeo lookup session. The commands themselves live in the README.

## Credentials

- `SOUNDEO_EMAIL` and `SOUNDEO_PASSWORD` are read from the environment with no defaults. Locally they come from the gitignored `.env` (copy `.env.example`; the committed values are dev fixtures only).
- The adapter logs in through Soundeo's login form (collecting any hidden form fields) and keeps the `snd` session cookie across searches; it re-logs in on session loss.
- A missing or rejected credential fails a Soundeo run loudly with the `soundeo_unavailable` error before any track is touched. Never commit real values.

## Base URI

- `SOUNDEO_BASE_URI` overrides the base URL (default `https://soundeo.com`) so a local stub can serve the login form and search pages without the live service.
- Searches hit `GET /search?q=<base title> <artist>` page 1 only, paced at about one request per second.
- Offline integration tests and acceptance use the in-repo stub (`scripts/soundeo-stub.mjs`, see the [acceptance runbook](acceptance.md)) through `SOUNDEO_BASE_URI`.

## Posture and limits

- The lookup uses an authenticated Soundeo web session and reads the search-results page; it knowingly crosses robots.txt's `/search` disallow for a single-user, human-paced lookup.
- A per-track unparseable page or transport failure is a typed unresolved failure, not a run-level error; credentials and login are the run-level failures.
- No downloads, purchases, account management, cart flows or bulk crawling are part of label-follower — see the parent spec's out-of-scope list.

## Secrets

Credentials live only in the environment (local `.env` or the deployment secret store), never in the repo; redaction covers headers, bodies and tokens in logs and telemetry.
