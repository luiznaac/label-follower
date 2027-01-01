package com.rafaelfo.labelfollower.integrations.database

import com.rafaelfo.labelfollower.integration.IntegrationTest
import com.rafaelfo.labelfollower.integration.getBean
import com.rafaelfo.labelfollower.models.CandidateEvidence
import com.rafaelfo.labelfollower.models.CandidateStatus
import com.rafaelfo.labelfollower.models.CandidateTriggerSource
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.usecases.OurInfoGateway
import com.rafaelfo.labelfollower.usecases.TrackRecorder
import com.rafaelfo.labelfollower.usecases.error.ConflictException
import com.rafaelfo.labelfollower.usecases.error.InvalidArgumentException
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe

@Tags("integration")
@IntegrationTest
class LabelCandidateIntegrationTest : StringSpec({

    val label = Label.seed("Monstercat", ownerKeys = setOf("monstercat"))
    val evidence = CandidateEvidence(
        spotifyAlbumId = "album-1",
        spotifyTrackId = "track-1",
        albumName = "Uncaged Vol. 1",
        artists = "Artist A, Artist B",
        releaseDate = "2026-12-01",
        trackName = "Surface",
        reportedLabel = "Different Label",
        ownerKeys = setOf("monstercat", "second owner"),
        triggerSource = CandidateTriggerSource.OWNER,
    )

    "persists a candidate with its evidence, snapshot fields and owner set through real MySQL" {
        val gateway = getBean<OurInfoGateway>()
        getBean<TrackRecorder>().record(label, emptySet())

        val candidate = gateway.recordCandidate(label, evidence)

        candidate.labelCanonicalName shouldBe "monstercat"
        candidate.labelDisplayName shouldBe "Monstercat"
        candidate.evidence shouldBe evidence
        candidate.status shouldBe CandidateStatus.PENDING
        gateway.getCandidate(candidate.id) shouldBe candidate
        gateway.getCandidates() shouldBe listOf(candidate)
        gateway.getCandidates(CandidateStatus.PENDING) shouldBe listOf(candidate)
        gateway.getCandidates(CandidateStatus.ACCEPTED) shouldBe emptyList()
    }

    "deduplicates candidates by label and spotify album id" {
        val gateway = getBean<OurInfoGateway>()
        val otherLabel = Label.seed("Hospital Records", ownerKeys = setOf("hospital records"))
        val recorder = getBean<TrackRecorder>()
        recorder.record(label, emptySet())
        recorder.record(otherLabel, emptySet())

        val first = gateway.recordCandidate(label, evidence)
        val rediscovered = gateway.recordCandidate(
            label,
            evidence.copy(
                albumName = "Changed Name",
                triggerSource = CandidateTriggerSource.SEARCH,
            ),
        )
        val otherLabelCandidate = gateway.recordCandidate(otherLabel, evidence)

        rediscovered shouldBe first
        rediscovered.evidence shouldBe evidence
        otherLabelCandidate.id shouldNotBe first.id
        gateway.getCandidates() shouldBe listOf(first, otherLabelCandidate)
    }

    "a rejected candidate stays rejected on rediscovery" {
        val gateway = getBean<OurInfoGateway>()
        getBean<TrackRecorder>().record(label, emptySet())
        val candidate = gateway.recordCandidate(label, evidence)

        val rejected = gateway.decideCandidate(candidate.id, CandidateStatus.REJECTED)

        rejected.status shouldBe CandidateStatus.REJECTED
        gateway.recordCandidate(label, evidence.copy(albumName = "Rediscovered")) shouldBe rejected
        gateway.getCandidates(CandidateStatus.REJECTED) shouldBe listOf(rejected)
        gateway.getCandidates(CandidateStatus.PENDING) shouldBe emptyList()
    }

    "a decided candidate is immutable" {
        val gateway = getBean<OurInfoGateway>()
        getBean<TrackRecorder>().record(label, emptySet())
        val candidate = gateway.recordCandidate(label, evidence)

        val accepted = gateway.decideCandidate(candidate.id, CandidateStatus.ACCEPTED)

        accepted.status shouldBe CandidateStatus.ACCEPTED
        shouldThrow<ConflictException> {
            gateway.decideCandidate(candidate.id, CandidateStatus.REJECTED)
        }
        gateway.recordCandidate(label, evidence.copy(trackName = "Another Track")) shouldBe accepted
        gateway.getCandidate(candidate.id) shouldBe accepted
    }

    "a candidate cannot be decided back to pending" {
        val gateway = getBean<OurInfoGateway>()
        getBean<TrackRecorder>().record(label, emptySet())
        val candidate = gateway.recordCandidate(label, evidence)

        shouldThrow<InvalidArgumentException> {
            gateway.decideCandidate(candidate.id, CandidateStatus.PENDING)
        }
        gateway.getCandidate(candidate.id)?.status shouldBe CandidateStatus.PENDING
    }

    "an unknown candidate cannot be read or decided" {
        val gateway = getBean<OurInfoGateway>()

        gateway.getCandidate(999) shouldBe null
        shouldThrow<ResourceNotFoundException> {
            gateway.decideCandidate(999, CandidateStatus.ACCEPTED)
        }
    }

    "confirming with both defaults adds the reported label alias and normalized owners" {
        val gateway = getBean<OurInfoGateway>()
        getBean<TrackRecorder>().record(label, emptySet())
        val candidate = gateway.recordCandidate(
            label,
            evidence.copy(
                reportedLabel = "Different Label",
                ownerKeys = setOf("℗ 2026 A24 Music", "Second Owner"),
            ),
        )

        val confirmed = gateway.confirmCandidate(candidate.id, addAlias = true, addOwners = true)

        confirmed.status shouldBe CandidateStatus.ACCEPTED
        val updated = gateway.getLabelBy(label.canonicalName)
        updated?.aliases shouldBe setOf("Monstercat", "Different Label")
        updated?.ownerKeys shouldBe setOf("monstercat", "a24 music", "second owner")
    }

    "confirming with addAlias only leaves the owners unchanged" {
        val gateway = getBean<OurInfoGateway>()
        getBean<TrackRecorder>().record(label, emptySet())
        val candidate = gateway.recordCandidate(label, evidence.copy(reportedLabel = "Different Label"))

        gateway.confirmCandidate(candidate.id, addAlias = true, addOwners = false).status shouldBe
            CandidateStatus.ACCEPTED
        val updated = gateway.getLabelBy(label.canonicalName)
        updated?.aliases shouldBe setOf("Monstercat", "Different Label")
        updated?.ownerKeys shouldBe setOf("monstercat")
    }

    "confirming with addOwners only leaves the aliases unchanged" {
        val gateway = getBean<OurInfoGateway>()
        getBean<TrackRecorder>().record(label, emptySet())
        val candidate = gateway.recordCandidate(
            label,
            evidence.copy(ownerKeys = setOf("℗ 2026 A24 Music")),
        )

        gateway.confirmCandidate(candidate.id, addAlias = false, addOwners = true).status shouldBe
            CandidateStatus.ACCEPTED
        val updated = gateway.getLabelBy(label.canonicalName)
        updated?.aliases shouldBe setOf("Monstercat")
        updated?.ownerKeys shouldBe setOf("monstercat", "a24 music")
    }

    "confirming an unknown candidate is a 404 and a decided candidate is a conflict" {
        val gateway = getBean<OurInfoGateway>()
        getBean<TrackRecorder>().record(label, emptySet())
        val candidate = gateway.recordCandidate(label, evidence)
        gateway.decideCandidate(candidate.id, CandidateStatus.REJECTED)

        shouldThrow<ResourceNotFoundException> {
            gateway.confirmCandidate(999, addAlias = true, addOwners = true)
        }
        shouldThrow<ConflictException> {
            gateway.confirmCandidate(candidate.id, addAlias = true, addOwners = true)
        }
        gateway.getCandidate(candidate.id)?.status shouldBe CandidateStatus.REJECTED
    }
})
