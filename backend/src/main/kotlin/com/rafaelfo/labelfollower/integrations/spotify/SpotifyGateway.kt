package com.rafaelfo.labelfollower.integrations.spotify

import com.rafaelfo.labelfollower.models.Album
import com.rafaelfo.labelfollower.models.CatalogInterval
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.ReleaseDate
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.models.TrackLookup
import com.rafaelfo.labelfollower.usecases.ExternalInfoGateway
import org.springframework.stereotype.Component

@Component
class SpotifyGateway(
    private val spotifyTrackGateway: SpotifyTrackGateway,
    private val spotifyAlbumGateway: SpotifyAlbumGateway,
    private val spotifyLabelGateway: SpotifyLabelGateway,
) : ExternalInfoGateway {

    override fun findTrackBy(isrc: String): TrackLookup? {
        val spotifyTrack = spotifyTrackGateway.findTrackBy(isrc) ?: return null
        val track = spotifyTrack.toTrack()
        val label = spotifyAlbumGateway.findAlbumBy(spotifyTrack)
            .toLabel(additionalArtistIds = spotifyTrack.artistIds())

        return TrackLookup(track = track, label = label)
    }

    override fun getAlbumsFrom(label: Label, interval: CatalogInterval): Set<Album> {
        val albums = spotifyLabelGateway.findAlbumsBy(label)
            .map { it.requireId() }
            .toSet()
            .let { spotifyAlbumGateway.findAlbumsById(it) }
            .filter { label.admits(it.requireLabel()) }
            .filter { interval.contains(ReleaseDate.parse(it.requireReleaseDate())) }
        val tracksById = tracksById(albums.flatMap { it.requireTrackItems() }.map { it.requireId() }.toSet())

        return albums.map { album ->
            Album(
                albumId = album.requireId(),
                name = album.requireName(),
                releaseDate = ReleaseDate.parse(album.requireReleaseDate()),
                albumType = album.requireAlbumType(),
                tracks = album.requireTrackItems().mapNotNull { tracksById[it.requireId()] }.toSet(),
            )
        }.toSet()
    }

    private fun tracksById(trackIds: Set<String>): Map<String, Track> =
        if (trackIds.isEmpty()) {
            emptyMap()
        } else {
            spotifyTrackGateway.findTracksById(trackIds).associate { it.requireId() to it.toTrack() }
        }
}
