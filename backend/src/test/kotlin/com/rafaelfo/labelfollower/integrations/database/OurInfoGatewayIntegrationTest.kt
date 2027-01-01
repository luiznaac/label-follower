package com.rafaelfo.labelfollower.integrations.database

import com.rafaelfo.labelfollower.integration.IntegrationTest
import com.rafaelfo.labelfollower.integration.getBean
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.usecases.OurInfoGateway
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Tag

@Tag("integration")
@Tags("integration")
@IntegrationTest
class OurInfoGatewayIntegrationTest : StringSpec({

    "saves and reads a label with its tracks and copyrights through real MySQL" {
        val gateway = getBean<OurInfoGateway>()
        val label = Label(name = "Monstercat", copyrights = setOf("℗ 2026 Monstercat"))
        val tracks = setOf(
            Track(name = "Surface", isrc = "CA5KR2600001", spotifyId = "spotify-track-1"),
            Track(name = "Uncaged", isrc = "CA5KR2600002", spotifyId = "spotify-track-2"),
        )

        gateway.saveTracks(tracks, label)

        gateway.getTracksFrom(label) shouldBe tracks
        gateway.getLabelBy("Monstercat") shouldBe label
        gateway.getLabelBy("Unknown") shouldBe null
        gateway.getLabels() shouldBe setOf(label)
    }

    "re-saving the same label and tracks keeps the persisted rows unique" {
        val gateway = getBean<OurInfoGateway>()
        val label = Label(name = "Hospital Records", copyrights = setOf("℗ 2026 Hospital Records"))
        val tracks = setOf(Track(name = "Liquid", isrc = "GBKPL2600001", spotifyId = "spotify-track-3"))

        gateway.saveTracks(tracks, label)
        gateway.saveTracks(tracks, label)

        gateway.getTracksFrom(label) shouldBe tracks
        gateway.getLabelBy("Hospital Records") shouldBe label
        gateway.getLabels() shouldBe setOf(label)
    }
})
