package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Album
import com.rafaelfo.labelfollower.models.CatalogInterval
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.TrackLookup

interface ExternalInfoGateway {

    fun findTrackBy(isrc: String): TrackLookup?

    fun findTrackBySpotifyId(spotifyId: String): TrackLookup?

    fun searchAlbums(label: Label, interval: CatalogInterval): Set<Album>

    fun getAlbumsByArtists(artistIds: Set<String>, interval: CatalogInterval): Set<Album>
}
