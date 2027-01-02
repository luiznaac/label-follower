package com.rafaelfo.labelfollower.integrations.database

import com.rafaelfo.labelfollower.integration.IntegrationTest
import com.rafaelfo.labelfollower.integration.getBean
import com.rafaelfo.labelfollower.models.SoundeoConfig
import com.rafaelfo.labelfollower.usecases.SoundeoCheckStore
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

@Tags("integration")
@IntegrationTest
class SoundeoCheckStoreIntegrationTest : StringSpec({

    val sourceId = "4pX2kL9sQe7mN1vT8wYb3C"
    val inSoundeoId = "7rB5nM3dF6hJ2kP9xQwZ4e"
    val notInSoundeoId = "2sW8cV4gT1yH6uJ3zXaN7m"

    "returns null until a configuration is saved — no defaults" {
        val store = getBean<SoundeoCheckStore>()

        store.findConfig() shouldBe null
        transaction { SoundeoConfigTable.selectAll().count() } shouldBe 0
    }

    "saves and updates the single configuration row" {
        val store = getBean<SoundeoCheckStore>()
        val first = SoundeoConfig(sourceId, inSoundeoId, notInSoundeoId)
        val second = SoundeoConfig(
            sourcePlaylistId = "aaaaaaaaaaaaaaaaaaaaaa",
            inSoundeoPlaylistId = "bbbbbbbbbbbbbbbbbbbbbb",
            notInSoundeoPlaylistId = "cccccccccccccccccccccc",
        )

        store.saveConfig(first) shouldBe first
        store.findConfig() shouldBe first

        store.saveConfig(second) shouldBe second
        store.findConfig() shouldBe second
        transaction { SoundeoConfigTable.selectAll().count() } shouldBe 1
    }
})
