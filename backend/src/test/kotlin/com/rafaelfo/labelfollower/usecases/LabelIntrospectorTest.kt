package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Album
import com.rafaelfo.labelfollower.models.CatalogInterval
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.NewReleases
import com.rafaelfo.labelfollower.models.ReleaseDate
import com.rafaelfo.labelfollower.models.Track
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class LabelIntrospectorTest : StringSpec({

    val externalInfoGateway = mockk<ExternalInfoGateway>()
    val ourInfoGateway = mockk<OurInfoGateway>()
    val playlistRunGateway = mockk<PlaylistRunGateway>()
    val clock = Clock.fixed(Instant.parse("2027-01-01T12:00:00Z"), ZoneOffset.UTC)
    val labelDiscoverer = LabelDiscoverer(
        externalInfoGateway = externalInfoGateway,
        ourInfoGateway = ourInfoGateway,
        catalogWindow = CatalogWindow.parse("P3M"),
        clock = clock,
    )
    val introspector = LabelIntrospector(
        playlistRunGateway = playlistRunGateway,
        labelDiscoverer = labelDiscoverer,
    )
    val interval = CatalogInterval(
        since = Instant.parse("2026-10-01T12:00:00Z"),
        until = Instant.parse("2027-01-01T12:00:00Z"),
    )
    val label = Label.seed("Label 1", copyrights = setOf("Copyright 1"))
    val track1 = Track(name = "Track 1", isrc = "AABB123", spotifyId = "1")
    val track2 = Track(name = "Track 2", isrc = "CCDD456", spotifyId = "2")

    afterEach {
        clearMocks(externalInfoGateway, ourInfoGateway, playlistRunGateway)
    }

    "pure discovery yields new tracks and their albums without writing anything" {
        val knownTrack = Track(name = "Track 1", isrc = "AABB123", spotifyId = "1")
        val newTrack = Track(name = "Track 2", isrc = "CCDD456", spotifyId = "2")
        val knownAlbum = album(id = "album-known", tracks = setOf(knownTrack))
        val discoveredAlbum = album(id = "album-new", tracks = setOf(newTrack))

        every { externalInfoGateway.searchAlbums(label, interval) } returns setOf(knownAlbum, discoveredAlbum)
        every { externalInfoGateway.getAlbumsByArtists(label.artistIds, interval) } returns emptySet()
        every { playlistRunGateway.deliveredIsrcs(label) } returns setOf(knownTrack.isrc)

        introspector.discoverNewReleasesFrom(label) shouldBe NewReleases(
            albums = setOf(discoveredAlbum),
            tracks = setOf(newTrack),
        )

        verify(exactly = 1) {
            externalInfoGateway.searchAlbums(label, interval)
            externalInfoGateway.getAlbumsByArtists(label.artistIds, interval)
            playlistRunGateway.deliveredIsrcs(label)
        }
    }

    "reports no new releases when every track in the window is already known" {
        every { externalInfoGateway.searchAlbums(label, interval) } returns setOf(
            album(id = "album-1", tracks = setOf(track1, track2)),
        )
        every { externalInfoGateway.getAlbumsByArtists(label.artistIds, interval) } returns emptySet()
        every { playlistRunGateway.deliveredIsrcs(label) } returns setOf(track1.isrc, track2.isrc)

        introspector.discoverNewReleasesFrom(label) shouldBe NewReleases(
            albums = emptySet(),
            tracks = emptySet(),
        )

        verify(exactly = 1) { playlistRunGateway.deliveredIsrcs(label) }
    }

    "treats a recorded track that was never delivered to a playlist as a new track" {
        val recordedOrphan = Track(name = "Track 1", isrc = "AABB123", spotifyId = "1")
        val delivered = Track(name = "Track 2", isrc = "CCDD456", spotifyId = "2")
        every { externalInfoGateway.searchAlbums(label, interval) } returns setOf(
            album(id = "album-1", tracks = setOf(recordedOrphan, delivered)),
        )
        every { externalInfoGateway.getAlbumsByArtists(label.artistIds, interval) } returns emptySet()
        every { ourInfoGateway.knownTrackIsrcs(label.canonicalName) } returns setOf(
            recordedOrphan.isrc,
            delivered.isrc,
        )
        every { playlistRunGateway.deliveredIsrcs(label) } returns setOf(delivered.isrc)

        introspector.discoverNewReleasesFrom(label) shouldBe NewReleases(
            albums = setOf(album(id = "album-1", tracks = setOf(recordedOrphan, delivered))),
            tracks = setOf(recordedOrphan),
        )

        verify(exactly = 1) {
            playlistRunGateway.deliveredIsrcs(label)
        }
        verify(exactly = 0) {
            ourInfoGateway.knownTrackIsrcs(any())
        }
    }

    "resolve the same rolling window per read from the injected clock" {
        val mutableClock = MutableClock(Instant.parse("2027-01-01T12:00:00Z"))
        val clockedDiscoverer = LabelDiscoverer(
            externalInfoGateway = externalInfoGateway,
            ourInfoGateway = ourInfoGateway,
            catalogWindow = CatalogWindow.parse("P3M"),
            clock = mutableClock,
        )
        val clockedIntrospector = LabelIntrospector(
            playlistRunGateway = playlistRunGateway,
            labelDiscoverer = clockedDiscoverer,
        )
        val laterInterval = CatalogInterval(
            since = Instant.parse("2026-11-15T08:00:00Z"),
            until = Instant.parse("2027-02-15T08:00:00Z"),
        )
        every { playlistRunGateway.deliveredIsrcs(label) } returns emptySet()
        every { externalInfoGateway.searchAlbums(label, interval) } returns setOf(
            album(id = "album-1", tracks = setOf(track1)),
        )
        every { externalInfoGateway.getAlbumsByArtists(label.artistIds, interval) } returns emptySet()
        every { externalInfoGateway.searchAlbums(label, laterInterval) } returns setOf(
            album(id = "album-2", tracks = setOf(track2)),
        )
        every { externalInfoGateway.getAlbumsByArtists(label.artistIds, laterInterval) } returns emptySet()

        clockedIntrospector.discoverNewReleasesFrom(label) shouldBe NewReleases(
            albums = setOf(album(id = "album-1", tracks = setOf(track1))),
            tracks = setOf(track1),
        )
        mutableClock.now = Instant.parse("2027-02-15T08:00:00Z")
        clockedIntrospector.discoverNewReleasesFrom(label) shouldBe NewReleases(
            albums = setOf(album(id = "album-2", tracks = setOf(track2))),
            tracks = setOf(track2),
        )

        verify(exactly = 1) {
            externalInfoGateway.searchAlbums(label, interval)
            externalInfoGateway.searchAlbums(label, laterInterval)
        }
    }
})

private fun album(id: String, tracks: Set<Track>) = Album(
    albumId = id,
    name = "Album $id",
    releaseDate = ReleaseDate.parse("2026-12-01"),
    albumType = "album",
    tracks = tracks,
    reportedLabel = "Label 1",
    ownerKeys = emptySet(),
    artistIds = emptySet(),
    artistNames = emptyList(),
)
