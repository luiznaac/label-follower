package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.models.TrackLookup
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

class TrackFinderTest : StringSpec({

    val trackGateway = mockk<ExternalInfoGateway>()
    val finder = TrackFinder(trackGateway)

    afterEach {
        clearMocks(trackGateway)
    }

    "should correctly find track by isrc" {
        val isrc = "USRC11700001"
        val track = Track(name = "Track 1", isrc = isrc, spotifyId = "1")
        val lookup = TrackLookup(track = track, label = Label(name = "Label 1", copyrights = emptySet()))
        every { trackGateway.findTrackBy(any()) } returns lookup

        finder.findBy(isrc) shouldBe track

        verify(exactly = 1) {
            trackGateway.findTrackBy(isrc)
        }
    }

    "should return the single lookup with its album/label evidence" {
        val isrc = "USRC11700001"
        val track = Track(name = "Track 1", isrc = isrc, spotifyId = "1")
        val label = Label(name = "Label 1", copyrights = setOf("Label 1"))
        val lookup = TrackLookup(track = track, label = label)
        every { trackGateway.findTrackBy(any()) } returns lookup

        finder.findWithLabelBy(isrc) shouldBe lookup

        verify(exactly = 1) {
            trackGateway.findTrackBy(isrc)
        }
    }

    "should report a well-formed but unknown isrc as not found" {
        val isrc = "USXXX9900001"
        every { trackGateway.findTrackBy(any()) } returns null

        shouldThrow<ResourceNotFoundException> {
            finder.findBy(isrc)
        }
        shouldThrow<ResourceNotFoundException> {
            finder.findWithLabelBy(isrc)
        }
    }
})
