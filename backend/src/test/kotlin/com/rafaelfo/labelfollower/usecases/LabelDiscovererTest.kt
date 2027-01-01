package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Album
import com.rafaelfo.labelfollower.models.CandidateEvidence
import com.rafaelfo.labelfollower.models.CandidateStatus
import com.rafaelfo.labelfollower.models.CandidateTriggerSource
import com.rafaelfo.labelfollower.models.CatalogInterval
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.LabelCandidate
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

class LabelDiscovererTest : StringSpec({

    val externalInfoGateway = mockk<ExternalInfoGateway>()
    val ourInfoGateway = mockk<OurInfoGateway>()
    val clock = Clock.fixed(Instant.parse("2027-01-01T12:00:00Z"), ZoneOffset.UTC)
    val discoverer = LabelDiscoverer(
        externalInfoGateway = externalInfoGateway,
        ourInfoGateway = ourInfoGateway,
        catalogWindow = CatalogWindow.parse("P3M"),
        clock = clock,
    )
    val interval = CatalogInterval(
        since = Instant.parse("2026-10-01T12:00:00Z"),
        until = Instant.parse("2027-01-01T12:00:00Z"),
    )
    val label = Label.seed(
        reportedLabel = "Monstercat",
        ownerKeys = setOf("monstercat"),
        artistIds = setOf("artist-1", "artist-2"),
    )
    val track = Track(name = "Surface", isrc = "CA5KR2600001", spotifyId = "track-1")

    afterEach {
        clearMocks(externalInfoGateway, ourInfoGateway)
    }

    fun stubRecord() {
        every { ourInfoGateway.recordCandidate(label, any()) } answers {
            val evidence = secondArg<CandidateEvidence>()
            LabelCandidate(
                id = 1,
                labelCanonicalName = label.canonicalName,
                labelDisplayName = label.displayName,
                evidence = evidence,
                status = CandidateStatus.PENDING,
            )
        }
    }

    "admits an exact alias match found by label search and never proposes it as a candidate" {
        val admitted = album(
            id = "album-admitted",
            reportedLabel = "  MONSTERCAT ",
            ownerKeys = setOf("other-owner"),
        )
        every { externalInfoGateway.searchAlbums(label, interval) } returns setOf(admitted)
        every { externalInfoGateway.getAlbumsByArtists(label.artistIds, interval) } returns emptySet()

        val discovery = discoverer.discover(label)

        discovery.acceptedAlbums shouldBe setOf(admitted)
        discovery.candidates shouldBe emptyList()
        verify(exactly = 0) { ourInfoGateway.recordCandidate(any(), any()) }
    }

    "proposes an owner-matched album from search as an owner-triggered candidate with its evidence" {
        val ownerMatched = album(
            id = "album-owner",
            reportedLabel = "Different Label",
            ownerKeys = setOf("monstercat"),
            artistNames = listOf("Artist A", "Artist B"),
        )
        stubRecord()
        every { externalInfoGateway.searchAlbums(label, interval) } returns setOf(ownerMatched)
        every { externalInfoGateway.getAlbumsByArtists(label.artistIds, interval) } returns emptySet()

        val discovery = discoverer.discover(label)

        discovery.acceptedAlbums shouldBe emptySet()
        discovery.candidates.map { it.evidence } shouldBe listOf(
            CandidateEvidence(
                spotifyAlbumId = "album-owner",
                spotifyTrackId = "track-1",
                albumName = "Album album-owner",
                artists = "Artist A, Artist B",
                releaseDate = "2026-12-01",
                trackName = "Surface",
                reportedLabel = "Different Label",
                ownerKeys = setOf("monstercat"),
                triggerSource = CandidateTriggerSource.OWNER,
            ),
        )
    }

    "proposes an unmatched album from label search as a search-triggered candidate" {
        val unmatched = album(
            id = "album-search",
            reportedLabel = "Other Label",
            ownerKeys = setOf("other-owner"),
        )
        stubRecord()
        every { externalInfoGateway.searchAlbums(label, interval) } returns setOf(unmatched)
        every { externalInfoGateway.getAlbumsByArtists(label.artistIds, interval) } returns emptySet()

        val discovery = discoverer.discover(label)

        discovery.acceptedAlbums shouldBe emptySet()
        discovery.candidates.single().evidence.triggerSource shouldBe CandidateTriggerSource.SEARCH
    }

    "polls Get Artist's Albums for the persisted artist roster and admits or proposes releases" {
        val admitted = album(
            id = "album-roster-admitted",
            reportedLabel = "Monstercat",
            ownerKeys = setOf("monstercat"),
        )
        val rosterCandidate = album(
            id = "album-roster",
            reportedLabel = "Somewhere Else",
            ownerKeys = setOf("somewhere"),
        )
        stubRecord()
        every { externalInfoGateway.searchAlbums(label, interval) } returns emptySet()
        every { externalInfoGateway.getAlbumsByArtists(label.artistIds, interval) } returns setOf(
            admitted,
            rosterCandidate,
        )

        val discovery = discoverer.discover(label)

        discovery.acceptedAlbums shouldBe setOf(admitted)
        discovery.candidates.single().evidence.spotifyAlbumId shouldBe "album-roster"
        discovery.candidates.single().evidence.triggerSource shouldBe CandidateTriggerSource.ARTIST
        verify(exactly = 1) {
            externalInfoGateway.getAlbumsByArtists(setOf("artist-1", "artist-2"), interval)
        }
    }

    "prefers the owner trigger when the artist roster surfaces an owner-matched album" {
        val ownerMatched = album(
            id = "album-roster-owner",
            reportedLabel = "Somewhere Else",
            ownerKeys = setOf("monstercat"),
        )
        stubRecord()
        every { externalInfoGateway.searchAlbums(label, interval) } returns emptySet()
        every { externalInfoGateway.getAlbumsByArtists(label.artistIds, interval) } returns setOf(ownerMatched)

        discoverer.discover(label).candidates.single().evidence.triggerSource shouldBe
            CandidateTriggerSource.OWNER
    }

    "deduplicates an album surfaced by both sources into one recorded candidate" {
        val surfaced = album(
            id = "album-duplicate",
            reportedLabel = "Other Label",
            ownerKeys = setOf("other-owner"),
        )
        stubRecord()
        every { externalInfoGateway.searchAlbums(label, interval) } returns setOf(surfaced)
        every { externalInfoGateway.getAlbumsByArtists(label.artistIds, interval) } returns setOf(surfaced)

        val discovery = discoverer.discover(label)

        discovery.candidates.single().evidence.triggerSource shouldBe CandidateTriggerSource.ARTIST
        verify(exactly = 1) { ourInfoGateway.recordCandidate(label, any()) }
    }

    "keeps every candidate owner key and the anchor track snapshot on the proposal" {
        val ownerMatched = album(
            id = "album-owners",
            reportedLabel = "Different Label",
            ownerKeys = setOf("monstercat", "second owner"),
            tracks = setOf(
                Track(name = "Zeta", isrc = "CA5KR2600002", spotifyId = "track-z"),
                track,
            ),
        )
        stubRecord()
        every { externalInfoGateway.searchAlbums(label, interval) } returns setOf(ownerMatched)
        every { externalInfoGateway.getAlbumsByArtists(label.artistIds, interval) } returns emptySet()

        val evidence = discoverer.discover(label).candidates.single().evidence

        evidence.ownerKeys shouldBe setOf("monstercat", "second owner")
        evidence.spotifyTrackId shouldBe "track-1"
        evidence.trackName shouldBe "Surface"
    }

    "filters catalog previews by the strict signature without persisting candidates" {
        val admitted = album(id = "album-1", reportedLabel = "Monstercat")
        val other = album(id = "album-2", reportedLabel = "Other Label", ownerKeys = setOf("monstercat"))
        every { externalInfoGateway.searchAlbums(label, interval) } returns setOf(admitted, other)
        every { externalInfoGateway.getAlbumsByArtists(label.artistIds, interval) } returns emptySet()

        discoverer.catalogFrom(label) shouldBe setOf(admitted)
        verify(exactly = 0) { ourInfoGateway.recordCandidate(any(), any()) }
    }
})

private fun album(
    id: String,
    reportedLabel: String,
    ownerKeys: Set<String> = emptySet(),
    artistNames: List<String> = listOf("Artist"),
    tracks: Set<Track> = setOf(Track(name = "Surface", isrc = "CA5KR2600001", spotifyId = "track-1")),
) = Album(
    albumId = id,
    name = "Album $id",
    releaseDate = ReleaseDate.parse("2026-12-01"),
    albumType = "album",
    tracks = tracks,
    reportedLabel = reportedLabel,
    ownerKeys = ownerKeys,
    artistIds = setOf("artist-1"),
    artistNames = artistNames,
)
