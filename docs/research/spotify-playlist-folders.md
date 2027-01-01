---
source: https://developer.spotify.com/documentation/web-api/concepts/playlists
branch: research/spotify-playlist-folders
date: 2027-01-01
---

# Spotify playlist folders and the Web API

## Question

Is it possible to create Spotify playlists inside folders?

## Answer

No — not programmatically, and not through the Spotify Web API. Playlist folders are a client UI feature supported today in the desktop app, web player and mobile app; they show on all devices. The Web API neither returns them nor can create them.

Spotify's own Playlists concept page states:

> Folders are not returned through the Web API, nor can they be created using it.

(source: <https://developer.spotify.com/documentation/web-api/concepts/playlists>)

No playlist endpoint or playlist object exposes a folder or parent field:

- **Create Playlist** (`POST /users/{user_id}/playlists`) accepts only `name`, `public`, `collaborative`, `description` — <https://developer.spotify.com/documentation/web-api/reference/create-playlist>
- **Change Playlist Details** (`PUT /playlists/{playlist_id}`) accepts the same four fields — <https://developer.spotify.com/documentation/web-api/reference/change-playlist-details>
- **Add Items to Playlist** (`POST /playlists/{playlist_id}/tracks`) accepts `uris` and `position` — <https://developer.spotify.com/documentation/web-api/reference/add-items-to-playlist>
- **Get Current User's Playlists** and **Get List of User's Playlists** return paged flat playlist lists with no folder or parent reference in the schema — <https://developer.spotify.com/documentation/web-api/reference/get-a-list-of-current-users-playlists>, <https://developer.spotify.com/documentation/web-api/reference/get-list-users-playlists>
- The OpenAPI schema confirms the documented fields: <https://developer.spotify.com/reference/web-api/open-api-schema.yaml>

The client UI feature is documented by Spotify Support: "You need to use the desktop app, web player, and mobile app to make playlist folders, but they show on all devices." — <https://support.spotify.com/us/article/playlist-folders/>

## Why (official position)

The feature request on Spotify's own `spotify/web-api` GitHub repository was closed `wontfix` in 2018: the desktop implementation lacks folder IDs and does not lend itself to a resource-based API.

## Community sources

- `author`: arirawr (Spotify)
  `venue`: github (spotify/web-api issue thread)
  `date`: 2018-06-13
  `permalink`: https://github.com/spotify/web-api/issues/38#issuecomment-396925978
  Claim summary: the desktop implementation has no folder IDs, so "we are not able to support playlist folders in the Web API."

- `author`: arirawr (Spotify)
  `venue`: github (spotify/web-api issue thread)
  `date`: 2018-06-14
  `permalink`: https://github.com/spotify/web-api/issues/93#issuecomment-397222320
  Claim summary: repeats that playlist folders cannot be supported in the Web API; the request is closed wontfix.

- `author`: thelinmichael (Spotify)
  `venue`: github (spotify/web-api issue thread)
  `date`: 2015-07-28
  `permalink`: https://github.com/spotify/web-api/issues/93#issuecomment-125667139
  Claim summary: the API "doesn't expose folders in any way right now" and there were "no short-term plans on adding it."

- `author`: hughrawlinson (Spotify)
  `venue`: github (spotify/web-api issue thread)
  `date`: 2017-09-06
  `permalink`: https://github.com/spotify/web-api/issues/38#issuecomment-327455573
  Claim summary: folder-API users are "a rather small group of users and developers," explaining the low priority.

## Implication for label-follower

Playlist creation and consolidation cannot place playlists in folders. If folder semantics are wanted, store the grouping externally (label → playlist mapping in our own store) and accept that the Spotify UI grouping is manual, or create the playlist with a name convention that the user can sort into folders by hand.
