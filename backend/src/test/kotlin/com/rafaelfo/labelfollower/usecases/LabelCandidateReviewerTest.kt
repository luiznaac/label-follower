package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.CandidateEvidence
import com.rafaelfo.labelfollower.models.CandidateStatus
import com.rafaelfo.labelfollower.models.CandidateTriggerSource
import com.rafaelfo.labelfollower.models.LabelCandidate
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

class LabelCandidateReviewerTest : StringSpec({

    val gateway = mockk<OurInfoGateway>()
    val reviewer = LabelCandidateReviewer(gateway)
    val pending = LabelCandidate(
        id = 7,
        labelCanonicalName = "monstercat",
        labelDisplayName = "Monstercat",
        evidence = CandidateEvidence(
            spotifyAlbumId = "album-1",
            spotifyTrackId = "track-1",
            albumName = "Uncaged Vol. 1",
            artists = "Artist A",
            releaseDate = "2026-12-01",
            trackName = "Surface",
            reportedLabel = "Different Label",
            ownerKeys = setOf("monstercat"),
            triggerSource = CandidateTriggerSource.OWNER,
        ),
        status = CandidateStatus.PENDING,
    )

    afterEach {
        clearMocks(gateway)
    }

    "lists pending candidates by default and forwards an explicit status" {
        every { gateway.getCandidates(CandidateStatus.PENDING) } returns listOf(pending)
        every { gateway.getCandidates(CandidateStatus.REJECTED) } returns emptyList()

        reviewer.list() shouldBe listOf(pending)
        reviewer.list(CandidateStatus.REJECTED) shouldBe emptyList()
    }

    "confirms a candidate adding both the alias and the owners by default" {
        every { gateway.confirmCandidate(7, addAlias = true, addOwners = true) } returns pending

        reviewer.confirm(7) shouldBe pending
    }

    "forwards explicit confirm flags" {
        every { gateway.confirmCandidate(7, addAlias = false, addOwners = false) } returns pending

        reviewer.confirm(7, addAlias = false, addOwners = false) shouldBe pending
    }

    "rejects a candidate through the decision path" {
        val rejected = pending.copy(status = CandidateStatus.REJECTED)
        every { gateway.decideCandidate(7, CandidateStatus.REJECTED) } returns rejected

        reviewer.reject(7) shouldBe rejected
        verify(exactly = 1) { gateway.decideCandidate(7, CandidateStatus.REJECTED) }
    }
})
