package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk

class TrackFinderTest : StringSpec({

    val trackGateway = mockk<ExternalInfoGateway>()
    val finder = TrackFinder(trackGateway)

    "should correctly find track by isrc" {
        val isrc = "USRC11700001"
        val track = Track(name = "Track 1", isrc = isrc, spotifyId = "1")
        coEvery { trackGateway.findTrackBy(any()) } returns track

        finder.findBy(isrc) shouldBe track

        coVerify(exactly = 1) {
            trackGateway.findTrackBy(isrc)
        }
    }

    "should report a well-formed but unknown isrc as not found" {
        val isrc = "USXXX9900001"
        coEvery { trackGateway.findTrackBy(any()) } returns null

        shouldThrow<ResourceNotFoundException> {
            finder.findBy(isrc)
        }
    }
})
