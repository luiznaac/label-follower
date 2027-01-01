package com.rafaelfo.labelfollower.integrations.database

import com.rafaelfo.labelfollower.integration.IntegrationTest
import com.rafaelfo.labelfollower.integration.getBean
import com.rafaelfo.labelfollower.models.Album
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.ReleaseDate
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.usecases.OurInfoGateway
import com.rafaelfo.labelfollower.usecases.PlaylistRunGateway
import com.rafaelfo.labelfollower.usecases.TrackRecorder
import com.rafaelfo.labelfollower.usecases.UnitOfWork
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

@Tags("integration")
@IntegrationTest
class UnitOfWorkIntegrationTest : StringSpec({

    val track = Track(name = "Surface", isrc = "CA5KR2600001", spotifyId = "spotify-track-1")
    val release = Album(
        albumId = "spotify-album-1",
        name = "Surface",
        releaseDate = ReleaseDate.parse("2026-12-01"),
        albumType = "album",
        tracks = setOf(track),
        reportedLabel = "Monstercat",
        ownerKeys = emptySet(),
        artistIds = emptySet(),
        artistNames = emptyList(),
    )

    "nested calls join the unit-of-work transaction and roll back together" {
        val unitOfWork = getBean<UnitOfWork>()
        val recorder = getBean<TrackRecorder>()
        val gateway = getBean<OurInfoGateway>()
        val label = Label.seed(reportedLabel = "Monstercat")

        shouldThrow<IllegalStateException> {
            unitOfWork.inTransaction {
                recorder.record(label, setOf(release))
                throw IllegalStateException("boom")
            }
        }

        gateway.getLabelBy(label.canonicalName) shouldBe null
        gateway.knownTrackIsrcs(label.canonicalName) shouldBe emptySet()
        transaction {
            LabelTable.selectAll().count() shouldBe 0
            AlbumTable.selectAll().count() shouldBe 0
            AlbumTrackTable.selectAll().count() shouldBe 0
            TrackTable.selectAll().count() shouldBe 0
        }
    }

    "commits recording and run completion in one transaction" {
        val unitOfWork = getBean<UnitOfWork>()
        val recorder = getBean<TrackRecorder>()
        val gateway = getBean<OurInfoGateway>()
        val runs = getBean<PlaylistRunGateway>()
        val label = Label.seed(reportedLabel = "Monstercat")
        recorder.record(label, emptySet())
        val run = runs.createRun(label, "playlist-1")

        unitOfWork.inTransaction {
            recorder.record(label, setOf(release))
            runs.markRunComplete(run.id)
        }

        gateway.knownTrackIsrcs(label.canonicalName) shouldBe setOf(track.isrc)
        runs.findOpenRun(label) shouldBe null
    }

    "rolls the recording back when run completion fails in the same transaction" {
        val unitOfWork = getBean<UnitOfWork>()
        val recorder = getBean<TrackRecorder>()
        val gateway = getBean<OurInfoGateway>()
        val runs = getBean<PlaylistRunGateway>()
        val label = Label.seed(reportedLabel = "Monstercat")
        recorder.record(label, emptySet())
        val run = runs.createRun(label, "playlist-1")
        runs.markRunFailed(run.id)

        shouldThrow<IllegalStateException> {
            unitOfWork.inTransaction {
                recorder.record(label, setOf(release))
                runs.markRunComplete(run.id)
            }
        }

        gateway.knownTrackIsrcs(label.canonicalName) shouldBe emptySet()
        transaction {
            AlbumTable.selectAll().count() shouldBe 0
            AlbumTrackTable.selectAll().count() shouldBe 0
            LabelTrackTable.selectAll().count() shouldBe 0
        }
        runs.findOpenRun(label) shouldBe null
    }
})
