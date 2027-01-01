package com.rafaelfo.labelfollower.integrations.spotify.responses

import com.rafaelfo.labelfollower.integrations.spotify.models.SpotifyAlbum
import com.rafaelfo.labelfollower.integrations.spotify.models.SpotifyTrack

data class SearchResponse(
    val tracks: TrackItems? = null,
    val albums: AlbumItems? = null,
)

data class TrackItems(
    val items: List<SpotifyTrack?>? = null,
    val limit: Int? = null,
    val offset: Int? = null,
    val total: Int? = null,
)

data class AlbumItems(
    val items: List<SpotifyAlbum?>? = null,
    val limit: Int? = null,
    val offset: Int? = null,
    val total: Int? = null,
)
