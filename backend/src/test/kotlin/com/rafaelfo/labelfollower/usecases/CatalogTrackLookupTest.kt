package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.TrackSearchRow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

class CatalogTrackLookupTest : StringSpec({

    "tries the track's artists in order and stops at the first query that yields a match" {
        val gateway = mockk<TrackSearchGateway>()
        every { gateway.search("One Night", "First Artist") } returns
            TrackSearchResult.Found(listOf(TrackSearchRow("Someone", "One Night", "/track/1.html")))
        every { gateway.search("One Night", "Second Artist") } returns
            TrackSearchResult.Found(listOf(TrackSearchRow("Second Artist", "One Night", "/track/2.html")))
        val lookup = CatalogTrackLookup(gateway)

        val outcome = lookup.lookup("One Night (Extended Mix)", listOf("First Artist", "Second Artist"))

        outcome shouldBe CatalogLookupOutcome.Found(
            url = "/track/2.html",
            row = TrackSearchRow("Second Artist", "One Night", "/track/2.html"),
        )
        verify(exactly = 1) { gateway.search("One Night", "First Artist") }
        verify(exactly = 1) { gateway.search("One Night", "Second Artist") }
    }

    "finds a match through a co-artist even when the first artist query finds none" {
        val gateway = mockk<TrackSearchGateway>()
        every { gateway.search("One Night", "Lead Artist") } returns
            TrackSearchResult.Found(listOf(TrackSearchRow("Other", "One Night", "/track/1.html")))
        every { gateway.search("One Night", "Co Artist") } returns
            TrackSearchResult.Found(listOf(TrackSearchRow("Co Artist", "One Night", "/track/2.html")))
        val lookup = CatalogTrackLookup(gateway)

        val outcome = lookup.lookup("One Night", listOf("Lead Artist", "Co Artist"))

        outcome shouldBe CatalogLookupOutcome.Found(
            url = "/track/2.html",
            row = TrackSearchRow("Co Artist", "One Night", "/track/2.html"),
        )
    }

    "continues past a failed artist query to a later match" {
        val gateway = mockk<TrackSearchGateway>()
        every { gateway.search("One Night", "First Artist") } returns
            TrackSearchResult.Failed(TrackSearchFailure.UNPARSEABLE_PAGE)
        every { gateway.search("One Night", "Co Artist") } returns
            TrackSearchResult.Found(listOf(TrackSearchRow("Co Artist", "One Night", "/track/2.html")))
        val lookup = CatalogTrackLookup(gateway)

        val outcome = lookup.lookup("One Night", listOf("First Artist", "Co Artist"))

        outcome shouldBe CatalogLookupOutcome.Found(
            url = "/track/2.html",
            row = TrackSearchRow("Co Artist", "One Night", "/track/2.html"),
        )
        verify(exactly = 1) { gateway.search("One Night", "First Artist") }
        verify(exactly = 1) { gateway.search("One Night", "Co Artist") }
    }

    "reports a confirmed miss only after every artist is tried" {
        val gateway = mockk<TrackSearchGateway>()
        every { gateway.search(any(), any()) } returns TrackSearchResult.Found(emptyList())
        val lookup = CatalogTrackLookup(gateway)

        val outcome = lookup.lookup("One Night", listOf("First Artist", "Second Artist"))

        outcome shouldBe CatalogLookupOutcome.Miss
        verify(exactly = 1) { gateway.search("One Night", "First Artist") }
        verify(exactly = 1) { gateway.search("One Night", "Second Artist") }
    }

    "returns an unresolved outcome when a query fails and no later artist matches" {
        val gateway = mockk<TrackSearchGateway>()
        every { gateway.search("One Night", "First Artist") } returns
            TrackSearchResult.Failed(TrackSearchFailure.UNPARSEABLE_PAGE)
        every { gateway.search("One Night", "Second Artist") } returns TrackSearchResult.Found(emptyList())
        val lookup = CatalogTrackLookup(gateway)

        val outcome = lookup.lookup("One Night", listOf("First Artist", "Second Artist"))

        outcome shouldBe CatalogLookupOutcome.Unresolved(TrackSearchFailure.UNPARSEABLE_PAGE)
    }
})
