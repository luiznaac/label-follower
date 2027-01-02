package com.rafaelfo.labelfollower.integrations.spotify

import com.rafaelfo.labelfollower.integrations.spotify.models.SpotifyAlbum
import com.rafaelfo.labelfollower.integrations.spotify.models.SpotifyTrack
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
    private val spotifyArtistGateway: SpotifyArtistGateway,
) : ExternalInfoGateway {

    override fun findTrackBy(isrc: String): TrackLookup? =
        spotifyTrackGateway.findTrackBy(isrc)?.let(::toTrackLookup)

    override fun findTrackBySpotifyId(spotifyId: String): TrackLookup? =
        spotifyTrackGateway.findTrackById(spotifyId)?.let(::toTrackLookup)

    private fun toTrackLookup(spotifyTrack: SpotifyTrack): TrackLookup {
        val track = spotifyTrack.toTrack()
        val label = spotifyAlbumGateway.findAlbumBy(spotifyTrack)
            .toLabel(additionalArtistIds = spotifyTrack.artistIds())
        return TrackLookup(track = track, label = label, artists = spotifyTrack.artistNames())
    }

    override fun searchAlbums(label: Label, interval: CatalogInterval): Set<Album> =
        toAlbums(
            albumsWithin(
                fullAlbums(spotifyLabelGateway.findAlbumsBy(label)),
                interval,
            ),
        )

    override fun getAlbumsByArtists(artistIds: Set<String>, interval: CatalogInterval): Set<Album> {
        val inWindowIds = albumsWithin(
            artistIds.flatMap { spotifyArtistGateway.findAlbumsByArtist(it) }.toSet(),
            interval,
        ).map { it.requireId() }.toSet()
        return if (inWindowIds.isEmpty()) {
            emptySet()
        } else {
            toAlbums(albumsWithin(spotifyAlbumGateway.findAlbumsById(inWindowIds), interval))
        }
    }

    private fun fullAlbums(simplifiedAlbums: Set<SpotifyAlbum>): Set<SpotifyAlbum> =
        spotifyAlbumGateway.findAlbumsById(simplifiedAlbums.map { it.requireId() }.toSet())

    private fun albumsWithin(albums: Set<SpotifyAlbum>, interval: CatalogInterval): List<SpotifyAlbum> =
        albums.filter { interval.contains(ReleaseDate.parse(it.requireReleaseDate())) }

    private fun toAlbums(albums: List<SpotifyAlbum>): Set<Album> {
        val tracksById = tracksById(albums.flatMap { it.requireTrackItems() }.map { it.requireId() }.toSet())

        return albums.map { album ->
            Album(
                albumId = album.requireId(),
                name = album.requireName(),
                releaseDate = ReleaseDate.parse(album.requireReleaseDate()),
                albumType = album.requireAlbumType(),
                tracks = album.requireTrackItems().mapNotNull { tracksById[it.requireId()] }.toSet(),
                reportedLabel = album.requireLabel(),
                ownerKeys = album.ownerKeys(),
                artistIds = album.artistIds(),
                artistNames = album.artistNames(),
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
