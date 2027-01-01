package com.rafaelfo.labelfollower.integrations.database

import com.rafaelfo.labelfollower.integration.IntegrationTest
import com.rafaelfo.labelfollower.integration.getBean
import com.rafaelfo.labelfollower.models.SoundeoConfig
import com.rafaelfo.labelfollower.usecases.SoundeoConfigStore
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

@Tags("integration")
@IntegrationTest
class SoundeoConfigStoreIntegrationTest : StringSpec({

    "starts unconfigured and persists a single saved config row" {
        val store = getBean<SoundeoConfigStore>()

        store.find() shouldBe null

        val config = SoundeoConfig(
            sourcePlaylistId = "4pX2kL9sQe7mN1vT8wYb3C",
            inSoundeoPlaylistId = "7rB5nM3dF6hJ2kP9xQwZ4e",
            notInSoundeoPlaylistId = "2sW8cV4gT1yH6uJ3zXaN7m",
        )
        store.save(config)

        store.find() shouldBe config
    }

    "saving again replaces the single row in place" {
        val store = getBean<SoundeoConfigStore>()
        store.save(
            SoundeoConfig(
                sourcePlaylistId = "4pX2kL9sQe7mN1vT8wYb3C",
                inSoundeoPlaylistId = "7rB5nM3dF6hJ2kP9xQwZ4e",
                notInSoundeoPlaylistId = "2sW8cV4gT1yH6uJ3zXaN7m",
            ),
        )

        val updated = SoundeoConfig(
            sourcePlaylistId = "5xQ9mN2bV7cX4zK8pL1wR6",
            inSoundeoPlaylistId = "6tY3nB8kM2vC9dF4hJ7sQ1",
            notInSoundeoPlaylistId = "9kW4pR6tY2bN7mX3vC8hJ5",
        )
        store.save(updated)

        store.find() shouldBe updated
        transaction { SoundeoConfigEntity.all().count() } shouldBe 1
    }
})
