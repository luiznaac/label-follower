package com.rafaelfo.labelfollower.integrations.database

import com.rafaelfo.labelfollower.integration.IntegrationTest
import com.rafaelfo.labelfollower.integration.getBean
import com.rafaelfo.labelfollower.models.AcceptedRelease
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.usecases.OurInfoGateway
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

@Tags("integration")
@IntegrationTest
class OurInfoGatewayIntegrationTest : StringSpec({

    "saves and reads a label signature through real MySQL" {
        val gateway = getBean<OurInfoGateway>()
        val label = Label.seed(
            reportedLabel = "Monstercat",
            copyrights = setOf("℗ 2026 Monstercat"),
            ownerKeys = setOf("monstercat"),
            artistIds = setOf("artist-1"),
        )

        gateway.saveLabel(label)

        gateway.getLabelBy("Monstercat") shouldBe label
        gateway.getLabelBy("monstercat") shouldBe label
        gateway.getLabelBy("Unknown") shouldBe null
        gateway.getLabels() shouldBe setOf(label)
    }

    "grows the alias, owner and artist sets from accepted releases" {
        val gateway = getBean<OurInfoGateway>()
        val anchor = Label.seed(
            reportedLabel = "Monstercat",
            ownerKeys = setOf("monstercat"),
            artistIds = setOf("artist-1"),
        )
        gateway.saveLabel(anchor)

        val grown = anchor.accepting(
            AcceptedRelease(
                reportedLabel = "  MONSTERCAT  Records ",
                ownerKeys = setOf("new owner"),
                artistIds = setOf("artist-2"),
            ),
        )
        gateway.saveLabel(grown)

        val stored = gateway.getLabelBy("monstercat")
        stored shouldBe grown
        stored?.displayName shouldBe "Monstercat"
        stored?.aliases shouldBe setOf("Monstercat", "  MONSTERCAT  Records ")
        stored?.ownerKeys shouldBe setOf("monstercat", "new owner")
        stored?.artistIds shouldBe setOf("artist-1", "artist-2")
        stored?.admits("Monstercat Records") shouldBe true
        stored?.admits("Monstercat Music") shouldBe false
        gateway.getLabels() shouldBe setOf(grown)
    }

    "re-saving the same label keeps the persisted rows unique" {
        val gateway = getBean<OurInfoGateway>()
        val label = Label.seed(
            reportedLabel = "Hospital Records",
            copyrights = setOf("℗ 2026 Hospital Records"),
            ownerKeys = setOf("hospital records"),
            artistIds = setOf("artist-3"),
        )

        gateway.saveLabel(label)
        gateway.saveLabel(label)

        gateway.getLabelBy("Hospital Records") shouldBe label
        gateway.getLabels() shouldBe setOf(label)
    }

    "an alias key already owned by another label is not stolen" {
        val gateway = getBean<OurInfoGateway>()
        val first = Label.seed(reportedLabel = "First Label")
        val second = Label.seed(reportedLabel = "Second Label")
            .copy(aliases = setOf("Second Label", "  FIRST  label "))

        gateway.saveLabel(first)
        gateway.saveLabel(second)

        gateway.getLabelBy("first label")?.aliases shouldBe setOf("First Label")
        gateway.getLabelBy("second label")?.aliases shouldBe setOf("Second Label")
    }

    "saves and reads a label with its tracks through real MySQL" {
        val gateway = getBean<OurInfoGateway>()
        val label = Label.seed(
            reportedLabel = "Monstercat",
            copyrights = setOf("℗ 2026 Monstercat"),
            ownerKeys = setOf("monstercat"),
        )
        val tracks = setOf(
            Track(name = "Surface", isrc = "CA5KR2600001", spotifyId = "spotify-track-1"),
            Track(name = "Uncaged", isrc = "CA5KR2600002", spotifyId = "spotify-track-2"),
        )

        gateway.saveTracks(tracks, label)

        gateway.getTracksFrom(label) shouldBe tracks
        gateway.getLabelBy("Monstercat") shouldBe label
        gateway.getLabels() shouldBe setOf(label)
    }
})
