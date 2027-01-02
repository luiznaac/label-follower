package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Isrc
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.models.TrackInput
import com.rafaelfo.labelfollower.models.TrackLookup
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.Runs
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify

class LabelFollowerTest : StringSpec({

    val externalInfoGateway = mockk<ExternalInfoGateway>()
    val ourInfoGateway = mockk<OurInfoGateway>()
    val trackRecorder = mockk<TrackRecorder>()
    val follower = LabelFollower(
        externalInfoGateway = externalInfoGateway,
        ourInfoGateway = ourInfoGateway,
        trackRecorder = trackRecorder,
    )

    val isrc = Isrc.parse("USRC11700001")
    val track = Track(name = "Track 1", isrc = isrc.value, spotifyId = "spotify-1")
    val label = Label.seed(
        reportedLabel = "Monstercat",
        copyrights = setOf("℗ 2026 Monstercat"),
        ownerKeys = setOf("monstercat"),
        artistIds = setOf("artist-1"),
    )
    val lookup = TrackLookup(track = track, label = label, artists = listOf("Artist A"))
    val resolvedTrack = ResolvedTrack(
        isrc = isrc.value,
        name = "Track 1",
        spotifyId = "spotify-1",
        artists = listOf("Artist A"),
    )

    afterEach {
        clearMocks(externalInfoGateway, ourInfoGateway, trackRecorder)
    }

    "resolves an ISRC lookup into a read-only preview" {
        every { externalInfoGateway.findTrackBy(isrc.value) } returns lookup
        every { ourInfoGateway.getLabelBy(label.canonicalName) } returns null

        follower.resolve(TrackInput.ByIsrc(isrc)) shouldBe LabelResolution(
            track = resolvedTrack,
            label = label,
            followed = false,
        )

        verify(exactly = 1) { externalInfoGateway.findTrackBy(isrc.value) }
        verify(exactly = 0) {
            externalInfoGateway.findTrackBySpotifyId(any())
            trackRecorder.record(any(), any(), any())
        }
    }

    "resolves a Spotify track-id lookup and reports an already-followed label" {
        every { externalInfoGateway.findTrackBySpotifyId("spotify-1") } returns lookup
        every { ourInfoGateway.getLabelBy(label.canonicalName) } returns label

        val resolution = follower.resolve(TrackInput.BySpotifyId("spotify-1"))

        resolution.track shouldBe resolvedTrack
        resolution.followed shouldBe true
        verify(exactly = 1) { externalInfoGateway.findTrackBySpotifyId("spotify-1") }
        verify(exactly = 0) {
            externalInfoGateway.findTrackBy(any())
            trackRecorder.record(any(), any(), any())
        }
    }

    "reports an unknown track as not found without writing" {
        every { externalInfoGateway.findTrackBy(isrc.value) } returns null

        shouldThrow<ResourceNotFoundException> {
            follower.resolve(TrackInput.ByIsrc(isrc))
        }
        shouldThrow<ResourceNotFoundException> {
            follower.follow(TrackInput.ByIsrc(isrc))
        }

        verify(exactly = 0) { trackRecorder.record(any(), any(), any()) }
    }

    "follow re-resolves server-side and records only the label signature" {
        every { externalInfoGateway.findTrackBySpotifyId("spotify-1") } returns lookup
        every { trackRecorder.record(label, emptySet(), emptySet()) } just Runs
        every { ourInfoGateway.getLabelBy(label.canonicalName) } returns label
        every { ourInfoGateway.recordedTrackCount(label.canonicalName) } returns 0

        follower.follow(TrackInput.BySpotifyId("spotify-1")) shouldBe FollowedLabel(label, 0)

        verify(exactly = 1) {
            externalInfoGateway.findTrackBySpotifyId("spotify-1")
            trackRecorder.record(label, emptySet(), emptySet())
        }
    }

    "follow returns the additively merged persisted label with its recorded track count" {
        val merged = label.copy(
            aliases = label.aliases + "Monstercat Records",
            ownerKeys = label.ownerKeys + "old owner",
            artistIds = label.artistIds + "old-artist",
            copyrights = label.copyrights + "old copyright",
        )
        every { externalInfoGateway.findTrackBy(isrc.value) } returns lookup
        every { trackRecorder.record(label, emptySet(), emptySet()) } just Runs
        every { ourInfoGateway.getLabelBy(label.canonicalName) } returns merged
        every { ourInfoGateway.recordedTrackCount(label.canonicalName) } returns 3

        follower.follow(TrackInput.ByIsrc(isrc)) shouldBe FollowedLabel(merged, recordedTrackCount = 3)
    }

    "lists followed labels with their recorded track counts" {
        val other = Label.seed("NCS")
        every { ourInfoGateway.getLabels() } returns setOf(other, label)
        every { ourInfoGateway.recordedTrackCount(label.canonicalName) } returns 2
        every { ourInfoGateway.recordedTrackCount(other.canonicalName) } returns 0

        follower.followedLabels() shouldBe listOf(
            FollowedLabel(label, recordedTrackCount = 2),
            FollowedLabel(other, recordedTrackCount = 0),
        )
    }
})
