package com.rafaelfo.labelfollower.integrations.database

import com.rafaelfo.labelfollower.integration.IntegrationTest
import com.rafaelfo.labelfollower.integration.getBean
import com.rafaelfo.labelfollower.models.SoundeoConfig
import com.rafaelfo.labelfollower.models.SoundeoOutcome
import com.rafaelfo.labelfollower.models.SoundeoRunStatus
import com.rafaelfo.labelfollower.models.SoundeoTrackOutcome
import com.rafaelfo.labelfollower.usecases.SoundeoCheckStore
import com.rafaelfo.labelfollower.usecases.error.ConflictException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Clock
import java.time.LocalDateTime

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

    "creates one open run at a time, releases and reclaims claims including stale ones" {
        val store = getBean<SoundeoCheckStore>()
        val clock = getBean<Clock>()

        store.findOpenRun() shouldBe null
        val run = store.createRun()

        run.status shouldBe SoundeoRunStatus.OPEN
        store.findOpenRun()?.id shouldBe run.id
        store.isClaimLive(run) shouldBe true
        store.claim(run.id) shouldBe false

        shouldThrow<ConflictException> { store.createRun() }

        store.releaseClaim(run.id)
        val released = checkNotNull(store.findOpenRun())

        store.isClaimLive(released) shouldBe false
        store.claim(run.id) shouldBe true
        store.claim(run.id) shouldBe false

        val stale = LocalDateTime.now(clock).minus(SOUNDEO_STALE_CLAIM_WINDOW).minusMinutes(1)
        transaction {
            SoundeoRunTable.update({ SoundeoRunTable.id eq EntityID(run.id, SoundeoRunTable) }) {
                it[claimedAt] = stale
            }
        }

        val staleRun = checkNotNull(store.findOpenRun())

        store.isClaimLive(staleRun) shouldBe false
        store.claim(run.id) shouldBe true
    }

    "persists per-track outcomes and movement progress, completes the run and returns it as latest" {
        val store = getBean<SoundeoCheckStore>()
        val run = store.createRun()
        val matched = SoundeoTrackOutcome(
            spotifyId = "track-in",
            name = "One Night",
            artists = listOf("Technogen", "Guest"),
            outcome = SoundeoOutcome.IN_SOUNDEO,
            soundeoUrl = "https://soundeo.com/track/1.html",
            reason = null,
        )
        val unresolved = SoundeoTrackOutcome(
            spotifyId = "track-unresolved",
            name = "Broken",
            artists = listOf("Someone"),
            outcome = SoundeoOutcome.UNRESOLVED,
            soundeoUrl = null,
            reason = "unparseable_page",
        )

        store.recordOutcome(run.id, matched)
        store.recordOutcome(run.id, matched.copy(addedToDestination = true, removedFromSource = true))
        store.recordOutcome(run.id, unresolved)
        store.recordOutcome(run.id, matched.copy(addedToDestination = true, removedFromSource = true))

        store.getRunOutcomes(run.id) shouldBe listOf(
            matched.copy(addedToDestination = true, removedFromSource = true),
            unresolved,
        )

        store.markRunComplete(run.id)

        store.findOpenRun() shouldBe null
        val latest = checkNotNull(store.findLatestRun())

        latest.run.id shouldBe run.id
        latest.run.status shouldBe SoundeoRunStatus.COMPLETE
        latest.outcomes shouldBe listOf(
            matched.copy(addedToDestination = true, removedFromSource = true),
            unresolved,
        )
    }

    "marks a run failed and frees the open slot for a fresh run" {
        val store = getBean<SoundeoCheckStore>()
        val run = store.createRun()

        store.markRunFailed(run.id)

        store.findOpenRun() shouldBe null
        checkNotNull(store.findLatestRun()).run.status shouldBe SoundeoRunStatus.FAILED
        store.createRun().status shouldBe SoundeoRunStatus.OPEN
    }
})
