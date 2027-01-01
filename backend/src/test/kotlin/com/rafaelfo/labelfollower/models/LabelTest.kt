package com.rafaelfo.labelfollower.models

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class LabelTest : StringSpec({

    val label = Label(
        canonicalName = "monstercat",
        displayName = "Monstercat",
        aliases = setOf("Monstercat", "Monstercat Records"),
        ownerKeys = setOf("monstercat"),
        artistIds = setOf("artist-1"),
    )

    "exact normalized alias match auto-admits a release" {
        label.admits("  MONSTERCAT ") shouldBe true
        label.admits("Monstercat Records") shouldBe true
        label.membershipOf(reportedLabel = "MONSTERCAT", reportedOwnerKeys = emptySet()) shouldBe
            LabelMembership.Admitted
    }

    "alias matching is exact and never contains or fuzzy" {
        label.admits("Monstercat Music") shouldBe false
        label.admits("Monster") shouldBe false
        label.admits("Monstercat Recordings") shouldBe false
    }

    "exact normalized owner match only creates a confirmation candidate" {
        label.membershipOf(reportedLabel = "Other Label", reportedOwnerKeys = setOf("MONSTERCAT")) shouldBe
            LabelMembership.Candidate(setOf("monstercat"))
        label.membershipOf(
            reportedLabel = "Other Label",
            reportedOwnerKeys = setOf("℗ 2026 Monstercat"),
        ) shouldBe LabelMembership.Candidate(setOf("monstercat"))
    }

    "alias match wins over an owner match" {
        label.membershipOf(reportedLabel = "Monstercat", reportedOwnerKeys = setOf("monstercat")) shouldBe
            LabelMembership.Admitted
    }

    "a release with no alias or owner match is unmatched" {
        label.membershipOf(reportedLabel = "Unknown", reportedOwnerKeys = setOf("unknown-owner")) shouldBe
            LabelMembership.Unmatched
    }

    "accepting a release grows the signature additively" {
        val grown = label.accepting(
            AcceptedRelease(
                reportedLabel = "Monstercat Records",
                ownerKeys = setOf("monstercat", "new owner"),
                artistIds = setOf("artist-2"),
            ),
        )

        label.aliases shouldBe setOf("Monstercat", "Monstercat Records")
        label.ownerKeys shouldBe setOf("monstercat")
        label.artistIds shouldBe setOf("artist-1")

        grown.aliases shouldBe setOf("Monstercat", "Monstercat Records")
        grown.ownerKeys shouldBe setOf("monstercat", "new owner")
        grown.artistIds shouldBe setOf("artist-1", "artist-2")
        grown.displayName shouldBe "Monstercat"
        grown.canonicalName shouldBe "monstercat"
    }
})
