package com.rafaelfo.labelfollower.integrations.spotify

import com.rafaelfo.labelfollower.integrations.spotify.models.SpotifyAlbum
import com.rafaelfo.labelfollower.integrations.spotify.models.SpotifyArtist
import com.rafaelfo.labelfollower.integrations.spotify.models.SpotifyCopyrights
import com.rafaelfo.labelfollower.integrations.spotify.models.SpotifyExternalIds
import com.rafaelfo.labelfollower.integrations.spotify.models.SpotifyTrack
import com.rafaelfo.labelfollower.integrations.spotify.responses.TrackItems
import com.rafaelfo.labelfollower.models.Album
import com.rafaelfo.labelfollower.models.CatalogInterval
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.ReleaseDate
import com.rafaelfo.labelfollower.models.ReleaseDatePrecision
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.models.TrackLookup
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Instant
import java.time.format.DateTimeParseException

class SpotifyGatewayTest : StringSpec({

    val spotifyTrackGateway = mockk<SpotifyTrackGateway>()
    val spotifyAlbumGateway = mockk<SpotifyAlbumGateway>()
    val spotifyLabelGateway = mockk<SpotifyLabelGateway>()
    val spotifyArtistGateway = mockk<SpotifyArtistGateway>()
    val gateway = SpotifyGateway(spotifyTrackGateway, spotifyAlbumGateway, spotifyLabelGateway, spotifyArtistGateway)
    val requestedLabel = Label.seed("Label 1")
    val interval = CatalogInterval(
        since = Instant.parse("2021-11-01T00:00:00Z"),
        until = Instant.parse("2021-12-01T00:00:00Z"),
    )

    afterEach {
        clearMocks(spotifyTrackGateway, spotifyAlbumGateway, spotifyLabelGateway, spotifyArtistGateway)
    }

    "should return releases with album metadata and tracks inside the interval" {
        val track = spotifyTrack(id = "track-1")
        val album = spotifyAlbum(
            id = "album-1",
            releaseDate = "2021-11-15",
            albumType = "single",
            tracks = listOf(track),
        )

        every { spotifyLabelGateway.findAlbumsBy(requestedLabel) } returns setOf(
            spotifyAlbum(id = "album-1", releaseDate = "2021-11-15"),
        )
        every { spotifyAlbumGateway.findAlbumsById(setOf("album-1")) } returns setOf(album)
        every { spotifyTrackGateway.findTracksById(setOf("track-1")) } returns setOf(track)

        gateway.searchAlbums(requestedLabel, interval) shouldBe setOf(
            Album(
                albumId = "album-1",
                name = "Album album-1",
                releaseDate = ReleaseDate("2021-11-15", ReleaseDatePrecision.DAY),
                albumType = "single",
                tracks = setOf(track.toTrack()),
                reportedLabel = "Label 1",
                ownerKeys = setOf("label 1"),
                artistIds = setOf("artist-track-1"),
                artistNames = listOf("Artist track-1"),
            ),
        )
        verify(exactly = 1) {
            spotifyTrackGateway.findTracksById(setOf("track-1"))
        }
    }

    "includes only releases whose precision-normalized date falls inside the half-open interval" {
        val track3 = spotifyTrack(id = "track-3")
        val track4 = spotifyTrack(id = "track-4")
        val track5 = spotifyTrack(id = "track-5")
        val track6 = spotifyTrack(id = "track-6")
        val albums = setOf(
            spotifyAlbum(
                id = "album-1",
                releaseDate = "2021-10-31",
                tracks = listOf(spotifyTrack(id = "track-1")),
            ),
            spotifyAlbum(
                id = "album-2",
                releaseDate = "2021-11-01",
                tracks = listOf(spotifyTrack(id = "track-2")),
            ),
            spotifyAlbum(id = "album-3", releaseDate = "2021-11-02", tracks = listOf(track3)),
            spotifyAlbum(id = "album-4", releaseDate = "2021", tracks = listOf(track4)),
            spotifyAlbum(id = "album-5", releaseDate = "2021-11", tracks = listOf(track5)),
            spotifyAlbum(id = "album-6", releaseDate = "2021-12", tracks = listOf(track6)),
            spotifyAlbum(
                id = "album-7",
                releaseDate = "2021-10",
                tracks = listOf(spotifyTrack(id = "track-7")),
            ),
        )

        every { spotifyLabelGateway.findAlbumsBy(requestedLabel) } returns setOf(
            spotifyAlbum(id = "album-1", releaseDate = "2021-10-31"),
            spotifyAlbum(id = "album-2", releaseDate = "2021-11-01"),
            spotifyAlbum(id = "album-3", releaseDate = "2021-11-02"),
            spotifyAlbum(id = "album-4", releaseDate = "2021"),
            spotifyAlbum(id = "album-5", releaseDate = "2021-11"),
            spotifyAlbum(id = "album-6", releaseDate = "2021-12"),
            spotifyAlbum(id = "album-7", releaseDate = "2021-10"),
        )
        every {
            spotifyAlbumGateway.findAlbumsById(
                setOf("album-1", "album-2", "album-3", "album-4", "album-5", "album-6", "album-7")
            )
        } returns albums
        every {
            spotifyTrackGateway.findTracksById(setOf("track-2", "track-3", "track-5"))
        } returns setOf(
            spotifyTrack(id = "track-2"),
            track3,
            track5,
        )

        val releases = gateway.searchAlbums(requestedLabel, interval)

        releases.map { it.albumId } shouldBe setOf("album-2", "album-3", "album-5")
        releases.flatMap { it.tracks } shouldBe setOf(
            spotifyTrack(id = "track-2").toTrack(),
            track3.toTrack(),
            track5.toTrack(),
        )
        verify(exactly = 1) {
            spotifyTrackGateway.findTracksById(setOf("track-2", "track-3", "track-5"))
        }
    }

    "normalizes month and year precision dates before applying the interval" {
        val monthAlbum = spotifyAlbum(
            id = "album-month",
            releaseDate = "2021-11",
            tracks = listOf(spotifyTrack(id = "track-month")),
        )
        val yearAlbum = spotifyAlbum(
            id = "album-year",
            releaseDate = "2021",
            tracks = listOf(spotifyTrack(id = "track-year")),
        )
        val monthOnlyInterval = CatalogInterval(
            since = Instant.parse("2021-11-30T00:00:00Z"),
            until = Instant.parse("2021-12-31T00:00:00Z"),
        )

        every { spotifyLabelGateway.findAlbumsBy(requestedLabel) } returns setOf(
            spotifyAlbum(id = "album-month", releaseDate = "2021-11"),
            spotifyAlbum(id = "album-year", releaseDate = "2021"),
        )
        every {
            spotifyAlbumGateway.findAlbumsById(setOf("album-month", "album-year"))
        } returns setOf(monthAlbum, yearAlbum)
        every {
            spotifyTrackGateway.findTracksById(setOf("track-month"))
        } returns setOf(spotifyTrack(id = "track-month"))

        val releases = gateway.searchAlbums(requestedLabel, monthOnlyInterval)

        releases.map { it.albumId } shouldBe setOf("album-month")
    }

    "should throw when an album has a malformed release date" {
        val album = spotifyAlbum(id = "album-1", releaseDate = "not-a-date")

        every { spotifyLabelGateway.findAlbumsBy(requestedLabel) } returns setOf(
            spotifyAlbum(id = "album-1", releaseDate = "not-a-date"),
        )
        every { spotifyAlbumGateway.findAlbumsById(setOf("album-1")) } returns setOf(album)

        shouldThrow<DateTimeParseException> {
            gateway.searchAlbums(requestedLabel, interval)
        }
    }

    "should throw when an album has an invalid year-month release date" {
        val album = spotifyAlbum(id = "album-1", releaseDate = "2021-13")

        every { spotifyLabelGateway.findAlbumsBy(requestedLabel) } returns setOf(
            spotifyAlbum(id = "album-1", releaseDate = "2021-13"),
        )
        every { spotifyAlbumGateway.findAlbumsById(setOf("album-1")) } returns setOf(album)

        shouldThrow<DateTimeParseException> {
            gateway.searchAlbums(requestedLabel, interval)
        }
    }

    "should find tracks once with deduplicated ids and collapse duplicated tracks" {
        val track1 = spotifyTrack(id = "track-1")
        val track2 = spotifyTrack(id = "track-2")
        val album1 = spotifyAlbum(
            id = "album-1",
            releaseDate = "2021-11-15",
            tracks = listOf(track1, track2),
        )
        val album2 = spotifyAlbum(id = "album-2", releaseDate = "2021-11-15", tracks = listOf(track1))

        every { spotifyLabelGateway.findAlbumsBy(requestedLabel) } returns setOf(
            spotifyAlbum(id = "album-1", releaseDate = "2021-11-15"),
            spotifyAlbum(id = "album-2", releaseDate = "2021-11-15"),
        )
        every { spotifyAlbumGateway.findAlbumsById(setOf("album-1", "album-2")) } returns setOf(
            album1,
            album2,
        )
        every {
            spotifyTrackGateway.findTracksById(setOf("track-1", "track-2"))
        } returns setOf(track1, track2)

        gateway.searchAlbums(requestedLabel, interval)
            .flatMap { it.tracks }.toSet() shouldBe setOf(track1.toTrack(), track2.toTrack())

        verify(exactly = 1) { spotifyTrackGateway.findTracksById(setOf("track-1", "track-2")) }
    }

    "searchAlbums returns every in-window album with its signature evidence" {
        val candidate = spotifyAlbum(
            id = "album-other",
            releaseDate = "2021-11-15",
            label = "Other Label",
            artists = listOf(SpotifyArtist(id = "artist-a", name = "Artist A")),
            copyrights = listOf(
                SpotifyCopyrights(text = "℗ 2021 Label 1", type = "P"),
                SpotifyCopyrights(text = "© 2021 Label 1 Publishing", type = "C"),
            ),
            tracks = listOf(spotifyTrack(id = "track-1")),
        )

        every { spotifyLabelGateway.findAlbumsBy(requestedLabel) } returns setOf(
            spotifyAlbum(id = "album-other", releaseDate = "2021-11-15", label = "Other Label"),
        )
        every { spotifyAlbumGateway.findAlbumsById(setOf("album-other")) } returns setOf(candidate)
        every { spotifyTrackGateway.findTracksById(setOf("track-1")) } returns setOf(
            spotifyTrack(id = "track-1"),
        )

        gateway.searchAlbums(requestedLabel, interval) shouldBe setOf(
            Album(
                albumId = "album-other",
                name = "Album album-other",
                releaseDate = ReleaseDate("2021-11-15", ReleaseDatePrecision.DAY),
                albumType = "album",
                tracks = setOf(spotifyTrack(id = "track-1").toTrack()),
                reportedLabel = "Other Label",
                ownerKeys = setOf("label 1"),
                artistIds = setOf("artist-a", "artist-track-1"),
                artistNames = listOf("Artist A", "Artist track-1"),
            ),
        )
    }

    "polls artist roster albums through Get Artist's Albums and keeps the in-window ones" {
        every { spotifyArtistGateway.findAlbumsByArtist("artist-1") } returns setOf(
            simplifiedAlbum(id = "album-in", releaseDate = "2021-11-15"),
            simplifiedAlbum(id = "album-out", releaseDate = "2021-10-15"),
        )
        every { spotifyArtistGateway.findAlbumsByArtist("artist-2") } returns setOf(
            simplifiedAlbum(id = "album-in-2", releaseDate = "2021-11"),
        )
        every {
            spotifyAlbumGateway.findAlbumsById(setOf("album-in", "album-in-2"))
        } returns setOf(
            spotifyAlbum(
                id = "album-in",
                releaseDate = "2021-11-15",
                tracks = listOf(spotifyTrack(id = "track-in")),
            ),
            spotifyAlbum(
                id = "album-in-2",
                releaseDate = "2021-11",
                tracks = listOf(spotifyTrack(id = "track-in-2")),
            ),
        )
        every {
            spotifyTrackGateway.findTracksById(setOf("track-in", "track-in-2"))
        } returns setOf(spotifyTrack(id = "track-in"), spotifyTrack(id = "track-in-2"))

        gateway.getAlbumsByArtists(setOf("artist-1", "artist-2"), interval)
            .map { it.albumId } shouldBe setOf("album-in", "album-in-2")

        verify(exactly = 1) {
            spotifyArtistGateway.findAlbumsByArtist("artist-1")
            spotifyArtistGateway.findAlbumsByArtist("artist-2")
            spotifyAlbumGateway.findAlbumsById(setOf("album-in", "album-in-2"))
        }
    }

    "should return the track with its album label evidence in one lookup" {
        val isrc = "ISRC-1"
        val track = spotifyTrack(id = "track-1", isrc = isrc)
        val album = spotifyAlbum(
            id = "album-1",
            releaseDate = "2023-06-01",
            label = "Awesome Records",
            copyrights = listOf(
                SpotifyCopyrights(text = "℗ 2023 Awesome", type = "P"),
                SpotifyCopyrights(text = "© 2023 Awesome Publishing", type = "C"),
            ),
            artists = listOf(SpotifyArtist(id = "album-artist", name = "Album Artist")),
            tracks = listOf(spotifyTrack(id = "featured-track")),
        )

        every { spotifyTrackGateway.findTrackBy(isrc) } returns track
        every { spotifyAlbumGateway.findAlbumBy(track) } returns album

        gateway.findTrackBy(isrc) shouldBe TrackLookup(
            track = Track(name = "Track track-1", isrc = isrc, spotifyId = "track-1"),
            label = Label(
                canonicalName = "awesome records",
                displayName = "Awesome Records",
                aliases = setOf("Awesome Records"),
                ownerKeys = setOf("awesome"),
                artistIds = setOf("album-artist", "artist-featured-track", "artist-track-1"),
                copyrights = setOf("℗ 2023 Awesome", "© 2023 Awesome Publishing"),
            ),
            artists = listOf("Artist track-1"),
        )

        verify(exactly = 1) {
            spotifyTrackGateway.findTrackBy(isrc)
            spotifyAlbumGateway.findAlbumBy(track)
        }
    }

    "should return null when the spotify search finds no track" {
        val isrc = "USXXX9900001"

        every { spotifyTrackGateway.findTrackBy(isrc) } returns null

        gateway.findTrackBy(isrc) shouldBe null

        verify(exactly = 0) {
            spotifyAlbumGateway.findAlbumBy(any())
        }
    }

    "should look up a track by Spotify id with its album label evidence" {
        val trackId = "4uLU6hMCjMI75M1A2tKUQC"
        val track = spotifyTrack(id = trackId, isrc = "ISRC-1")
        val album = spotifyAlbum(
            id = "album-1",
            releaseDate = "2023-06-01",
            label = "Awesome Records",
            copyrights = listOf(SpotifyCopyrights(text = "℗ 2023 Awesome", type = "P")),
            tracks = listOf(spotifyTrack(id = "featured-track")),
        )

        every { spotifyTrackGateway.findTrackById(trackId) } returns track
        every { spotifyAlbumGateway.findAlbumBy(track) } returns album

        gateway.findTrackBySpotifyId(trackId) shouldBe TrackLookup(
            track = Track(name = "Track $trackId", isrc = "ISRC-1", spotifyId = trackId),
            label = Label.seed(
                reportedLabel = "Awesome Records",
                copyrights = setOf("℗ 2023 Awesome"),
                ownerKeys = setOf("awesome"),
                artistIds = setOf("artist-featured-track", "artist-$trackId"),
            ),
            artists = listOf("Artist $trackId"),
        )

        verify(exactly = 1) {
            spotifyTrackGateway.findTrackById(trackId)
            spotifyAlbumGateway.findAlbumBy(track)
        }
    }

    "should return null when the Spotify track-id lookup finds no track" {
        every { spotifyTrackGateway.findTrackById("missing") } returns null

        gateway.findTrackBySpotifyId("missing") shouldBe null

        verify(exactly = 0) {
            spotifyAlbumGateway.findAlbumBy(any())
        }
    }
})

private fun spotifyTrack(
    id: String,
    name: String = "Track $id",
    isrc: String = "ISRC-$id",
) = SpotifyTrack(
    id = id,
    name = name,
    artists = setOf(SpotifyArtist(id = "artist-$id", name = "Artist $id")),
    album = null,
    external_ids = SpotifyExternalIds(isrc = isrc),
)

private fun spotifyAlbum(
    id: String,
    releaseDate: String,
    label: String = "Label 1",
    artists: List<SpotifyArtist?> = emptyList(),
    copyrights: List<SpotifyCopyrights> = listOf(SpotifyCopyrights(text = "℗ 2023 Label 1", type = "P")),
    albumType: String = "album",
    tracks: List<SpotifyTrack> = emptyList(),
) = SpotifyAlbum(
    id = id,
    name = "Album $id",
    artists = artists,
    copyrights = copyrights,
    tracks = TrackItems(items = tracks, limit = null, offset = null, total = null),
    label = label,
    release_date = releaseDate,
    album_type = albumType,
)

private fun simplifiedAlbum(
    id: String,
    releaseDate: String,
    name: String = "Album $id",
) = SpotifyAlbum(
    id = id,
    name = name,
    release_date = releaseDate,
    album_type = "album",
)
