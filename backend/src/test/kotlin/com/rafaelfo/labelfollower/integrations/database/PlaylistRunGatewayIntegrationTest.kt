package com.rafaelfo.labelfollower.integrations.database

import com.rafaelfo.labelfollower.integration.IntegrationTest
import com.rafaelfo.labelfollower.integration.getBean
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.PlaylistRunStatus
import com.rafaelfo.labelfollower.models.PlaylistRunTrack
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.usecases.PlaylistRunGateway
import com.rafaelfo.labelfollower.usecases.TrackRecorder
import com.rafaelfo.labelfollower.usecases.error.ConflictException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Clock
import java.time.LocalDateTime

@Tags("integration")
@IntegrationTest
class PlaylistRunGatewayIntegrationTest : StringSpec({

    "creates one open run per label" {
        val runs = getBean<PlaylistRunGateway>()
        val label = seedLabel("Monstercat")
        val otherLabel = seedLabel("Hospital Records")

        val run = runs.createRun(label, "playlist-1")

        run.status shouldBe PlaylistRunStatus.OPEN
        run.playlistId shouldBe "playlist-1"
        run.claimedAt shouldNotBe null
        runs.findOpenRun(label)?.id shouldBe run.id
        runs.findOpenRun(Label.seed("Unknown")) shouldBe null

        shouldThrow<ConflictException> {
            runs.createRun(label, "playlist-duplicate")
        }

        val otherRun = runs.createRun(otherLabel, "playlist-2")

        runs.findOpenRun(otherLabel)?.id shouldBe otherRun.id
        runs.findOpenRun(label)?.playlistId shouldBe "playlist-1"
    }

    "releases and reclaims claims, including stale ones" {
        val runs = getBean<PlaylistRunGateway>()
        val clock = getBean<Clock>()
        val label = seedLabel("Sweat It Out")
        val run = runs.createRun(label, "playlist-1")

        runs.isClaimLive(run) shouldBe true
        runs.claim(run.id) shouldBe false

        runs.releaseClaim(run.id)
        val released = checkNotNull(runs.findOpenRun(label))

        released.claimedAt shouldBe null
        runs.isClaimLive(released) shouldBe false
        runs.claim(run.id) shouldBe true
        runs.claim(run.id) shouldBe false

        val stale = LocalDateTime.now(clock).minus(STALE_CLAIM_WINDOW).minusMinutes(1)
        transaction {
            PlaylistRunTable.update({ PlaylistRunTable.id eq EntityID(run.id, PlaylistRunTable) }) {
                it[claimedAt] = stale
            }
        }

        val staleRun = checkNotNull(runs.findOpenRun(label))

        runs.isClaimLive(staleRun) shouldBe false
        runs.claim(run.id) shouldBe true
    }

    "appends tracks once, records per-track progress and resumes idempotently" {
        val runs = getBean<PlaylistRunGateway>()
        val label = seedLabel("NCS")
        val run = runs.createRun(label, "playlist-1")
        val trackA = Track(name = "Track A", isrc = "USNC10000001", spotifyId = "spot-a")
        val trackB = Track(name = "Track B", isrc = "USNC10000002", spotifyId = "spot-b")

        runs.appendTracks(run.id, setOf(trackA, trackB))
        runs.appendTracks(run.id, setOf(trackA, trackB))

        runs.getRunTracks(run.id).toSet() shouldBe setOf(
            PlaylistRunTrack(trackA, added = false),
            PlaylistRunTrack(trackB, added = false),
        )
        runs.getRunTracks(run.id).size shouldBe 2

        runs.recordTrackProgress(run.id, trackA.isrc, added = true)
        runs.appendTracks(run.id, setOf(trackA))

        runs.getRunTracks(run.id).toSet() shouldBe setOf(
            PlaylistRunTrack(trackA, added = true),
            PlaylistRunTrack(trackB, added = false),
        )
        runs.getRunTracks(run.id).size shouldBe 2

        val trackC = Track(name = "Track C", isrc = "USNC10000003", spotifyId = "spot-c")

        runs.appendTracks(run.id, setOf(trackC))

        runs.getRunTracks(run.id).toSet() shouldBe setOf(
            PlaylistRunTrack(trackA, added = true),
            PlaylistRunTrack(trackB, added = false),
            PlaylistRunTrack(trackC, added = false),
        )
    }

    "resumes the same open run without duplicating tracks or losing progress" {
        val runs = getBean<PlaylistRunGateway>()
        val label = seedLabel("Hospital Records")
        val trackA = Track(name = "Track A", isrc = "GBKPL2600001", spotifyId = "spot-a")
        val trackB = Track(name = "Track B", isrc = "GBKPL2600002", spotifyId = "spot-b")
        val firstAttempt = runs.createRun(label, "playlist-1")

        runs.appendTracks(firstAttempt.id, setOf(trackA))
        runs.recordTrackProgress(firstAttempt.id, trackA.isrc, added = true)
        runs.releaseClaim(firstAttempt.id)

        val resumed = checkNotNull(runs.findOpenRun(label))

        resumed.id shouldBe firstAttempt.id
        resumed.playlistId shouldBe "playlist-1"
        runs.claim(resumed.id) shouldBe true

        runs.appendTracks(resumed.id, setOf(trackA, trackB))

        runs.getRunTracks(resumed.id).toSet() shouldBe setOf(
            PlaylistRunTrack(trackA, added = true),
            PlaylistRunTrack(trackB, added = false),
        )
        runs.getRunTracks(resumed.id).size shouldBe 2

        runs.markRunComplete(resumed.id)

        runs.getRunTracks(resumed.id).size shouldBe 2
        runs.findOpenRun(label) shouldBe null
    }

    "reads delivered ISRCs as the union of added tracks across every run of the label" {
        val runs = getBean<PlaylistRunGateway>()
        val label = seedLabel("Monstercat")
        val otherLabel = seedLabel("NCS")
        val trackA = Track(name = "Track A", isrc = "USNC10000001", spotifyId = "spot-a")
        val trackB = Track(name = "Track B", isrc = "USNC10000002", spotifyId = "spot-b")
        val trackC = Track(name = "Track C", isrc = "USNC10000003", spotifyId = "spot-c")
        val trackD = Track(name = "Track D", isrc = "USNC10000004", spotifyId = "spot-d")

        val firstRun = runs.createRun(label, "playlist-1")
        runs.appendTracks(firstRun.id, setOf(trackA, trackB))
        runs.recordTrackProgress(firstRun.id, trackA.isrc, added = true)
        runs.markRunComplete(firstRun.id)

        runs.deliveredIsrcs(label) shouldBe setOf(trackA.isrc)

        val failedRun = runs.createRun(label, "playlist-2")
        runs.appendTracks(failedRun.id, setOf(trackC))
        runs.markRunFailed(failedRun.id)

        val thirdRun = runs.createRun(label, "playlist-3")
        runs.appendTracks(thirdRun.id, setOf(trackD))
        runs.recordTrackProgress(thirdRun.id, trackD.isrc, added = true)
        runs.markRunComplete(thirdRun.id)

        val otherRun = runs.createRun(otherLabel, "playlist-4")
        runs.appendTracks(otherRun.id, setOf(trackB))
        runs.recordTrackProgress(otherRun.id, trackB.isrc, added = true)

        runs.deliveredIsrcs(label) shouldBe setOf(trackA.isrc, trackD.isrc)
        runs.deliveredIsrcs(otherLabel) shouldBe setOf(trackB.isrc)
        runs.deliveredIsrcs(Label.seed("Unknown")) shouldBe emptySet()
    }

    "marks runs complete and failed, freeing the label for a new open run" {
        val runs = getBean<PlaylistRunGateway>()
        val label = seedLabel("Monstercat")
        val run = runs.createRun(label, "playlist-1")

        runs.markRunFailed(run.id)
        val failed = runRow(run.id)

        failed.status shouldBe "failed"
        failed.openLabelId shouldBe null
        failed.claimedAt shouldBe null
        runs.findOpenRun(label) shouldBe null

        val next = runs.createRun(label, "playlist-2")

        next.status shouldBe PlaylistRunStatus.OPEN
        runs.findOpenRun(label)?.id shouldBe next.id

        runs.markRunComplete(next.id)
        val complete = runRow(next.id)

        complete.status shouldBe "complete"
        complete.openLabelId shouldBe null
        complete.claimedAt shouldBe null
        runs.findOpenRun(label) shouldBe null
        runs.createRun(label, "playlist-3").playlistId shouldBe "playlist-3"
    }
})

private suspend fun seedLabel(name: String): Label {
    val label = Label.seed(name)
    getBean<TrackRecorder>().record(label, emptySet())
    return label
}

private data class RunRow(
    val status: String,
    val openLabelId: Int?,
    val claimedAt: LocalDateTime?,
)

private fun runRow(runId: Int): RunRow = transaction {
    val row = PlaylistRunTable.selectAll()
        .where { PlaylistRunTable.id eq EntityID(runId, PlaylistRunTable) }
        .single()
    RunRow(
        status = row[PlaylistRunTable.status],
        openLabelId = row[PlaylistRunTable.openLabelId],
        claimedAt = row[PlaylistRunTable.claimedAt],
    )
}
