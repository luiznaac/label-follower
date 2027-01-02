package com.rafaelfo.labelfollower.integrations.database

import com.rafaelfo.labelfollower.integration.IntegrationTest
import com.rafaelfo.labelfollower.integration.getBean
import com.rafaelfo.labelfollower.models.AcceptedRelease
import com.rafaelfo.labelfollower.models.Album
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.ReleaseDate
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.usecases.OurInfoGateway
import com.rafaelfo.labelfollower.usecases.TrackRecorder
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.jetbrains.exposed.v1.core.SqlLogger
import org.jetbrains.exposed.v1.core.Transaction
import org.jetbrains.exposed.v1.core.statements.StatementContext
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

@Tags("integration")
@IntegrationTest
class OurInfoGatewayIntegrationTest : StringSpec({

    "records and reads a label signature through real MySQL" {
        val recorder = getBean<TrackRecorder>()
        val gateway = getBean<OurInfoGateway>()
        val label = Label.seed(
            reportedLabel = "Monstercat",
            copyrights = setOf("℗ 2026 Monstercat"),
            ownerKeys = setOf("monstercat"),
            artistIds = setOf("artist-1"),
        )

        recorder.record(label, emptySet())

        gateway.getLabelBy("Monstercat") shouldBe label
        gateway.getLabelBy("monstercat") shouldBe label
        gateway.getLabelBy("Unknown") shouldBe null
        gateway.getLabels() shouldBe setOf(label)
    }

    "grows the alias, owner and artist sets from accepted releases" {
        val recorder = getBean<TrackRecorder>()
        val gateway = getBean<OurInfoGateway>()
        val anchor = Label.seed(
            reportedLabel = "Monstercat",
            ownerKeys = setOf("monstercat"),
            artistIds = setOf("artist-1"),
        )
        recorder.record(anchor, emptySet())

        val grown = anchor.accepting(
            AcceptedRelease(
                reportedLabel = "  MONSTERCAT  Records ",
                ownerKeys = setOf("new owner"),
                artistIds = setOf("artist-2"),
            ),
        )
        recorder.record(grown, emptySet())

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

    "re-recording the same label keeps the persisted rows unique" {
        val recorder = getBean<TrackRecorder>()
        val gateway = getBean<OurInfoGateway>()
        val label = Label.seed(
            reportedLabel = "Hospital Records",
            copyrights = setOf("℗ 2026 Hospital Records"),
            ownerKeys = setOf("hospital records"),
            artistIds = setOf("artist-3"),
        )

        recorder.record(label, emptySet())
        recorder.record(label, emptySet())

        gateway.getLabelBy("Hospital Records") shouldBe label
        gateway.getLabels() shouldBe setOf(label)
    }

    "an alias key already owned by another label is not stolen" {
        val recorder = getBean<TrackRecorder>()
        val gateway = getBean<OurInfoGateway>()
        val first = Label.seed(reportedLabel = "First Label")
        val second = Label.seed(reportedLabel = "Second Label")
            .copy(aliases = setOf("Second Label", "  FIRST  label "))

        recorder.record(first, emptySet())
        recorder.record(second, emptySet())

        gateway.getLabelBy("first label")?.aliases shouldBe setOf("First Label")
        gateway.getLabelBy("second label")?.aliases shouldBe setOf("Second Label")
    }

    "stores and clears the label playlist id, preserving it across label recordings" {
        val recorder = getBean<TrackRecorder>()
        val gateway = getBean<OurInfoGateway>()
        val label = Label.seed(reportedLabel = "Monstercat")
        recorder.record(label, emptySet())

        gateway.getLabelBy("Monstercat")?.playlistId shouldBe null

        gateway.setLabelPlaylistId(canonicalKey = label.canonicalName, playlistId = "playlist-1")

        gateway.getLabelBy("Monstercat")?.playlistId shouldBe "playlist-1"
        gateway.getLabels().single().playlistId shouldBe "playlist-1"

        recorder.record(label, emptySet())
        gateway.getLabelBy("Monstercat")?.playlistId shouldBe "playlist-1"

        gateway.clearLabelPlaylistId(canonicalKey = label.canonicalName)

        gateway.getLabelBy("Monstercat")?.playlistId shouldBe null
        gateway.getLabels().single().playlistId shouldBe null
    }

    "records a label with its albums and tracks through real MySQL" {
        val recorder = getBean<TrackRecorder>()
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
        val release = album(id = "spotify-album-1", name = "Surface", tracks = tracks)

        recorder.record(label, setOf(release))

        gateway.knownTrackIsrcs(label.canonicalName) shouldBe tracks.map { it.isrc }.toSet()
        gateway.knownTrackIsrcs("unknown") shouldBe emptySet()
        gateway.getLabelBy("Monstercat") shouldBe label
        gateway.getLabels() shouldBe setOf(label)

        transaction {
            val storedAlbum = AlbumTable.selectAll().single()
            storedAlbum[AlbumTable.spotifyId] shouldBe "spotify-album-1"
            storedAlbum[AlbumTable.name] shouldBe "Surface"
            storedAlbum[AlbumTable.releaseDate] shouldBe "2026-12-01"
            storedAlbum[AlbumTable.releaseDatePrecision] shouldBe "day"
            storedAlbum[AlbumTable.albumType] shouldBe "album"
            AlbumTrackTable.selectAll().count() shouldBe 2
            LabelTrackTable.selectAll().count() shouldBe 2
        }
    }

    "counts the recorded catalog tracks of a label" {
        val recorder = getBean<TrackRecorder>()
        val gateway = getBean<OurInfoGateway>()
        val label = Label.seed(reportedLabel = "Monstercat")
        val tracks = setOf(
            Track(name = "Surface", isrc = "CA5KR2600001", spotifyId = "spotify-track-1"),
            Track(name = "Uncaged", isrc = "CA5KR2600002", spotifyId = "spotify-track-2"),
        )

        gateway.recordedTrackCount(label.canonicalName) shouldBe 0
        gateway.recordedTrackCount("unknown") shouldBe 0

        recorder.record(label, setOf(album(id = "spotify-album-1", tracks = tracks)))

        gateway.recordedTrackCount(label.canonicalName) shouldBe 2
    }

    "records standalone run tracks linked to the label without an album" {
        val recorder = getBean<TrackRecorder>()
        val gateway = getBean<OurInfoGateway>()
        val label = Label.seed(reportedLabel = "Monstercat")
        val track = Track(name = "Surface", isrc = "CA5KR2600001", spotifyId = "spotify-track-1")

        recorder.record(label = label, albums = emptySet(), tracks = setOf(track))

        gateway.knownTrackIsrcs(label.canonicalName) shouldBe setOf(track.isrc)
        gateway.getLabelBy("Monstercat") shouldBe label
        transaction {
            TrackTable.selectAll().count() shouldBe 1
            LabelTrackTable.selectAll().count() shouldBe 1
            AlbumTable.selectAll().count() shouldBe 0
        }
    }

    "re-recording the same releases stays idempotent" {
        val recorder = getBean<TrackRecorder>()
        val gateway = getBean<OurInfoGateway>()
        val label = Label.seed(reportedLabel = "Monstercat")
        val tracks = setOf(
            Track(name = "Surface", isrc = "CA5KR2600001", spotifyId = "spotify-track-1"),
            Track(name = "Uncaged", isrc = "CA5KR2600002", spotifyId = "spotify-track-2"),
        )
        val release = album(
            id = "spotify-album-1",
            name = "Surface",
            tracks = tracks,
            releaseDate = "2026-12",
        )

        recorder.record(label, setOf(release))
        recorder.record(label, setOf(release))

        gateway.knownTrackIsrcs(label.canonicalName) shouldBe tracks.map { it.isrc }.toSet()
        transaction {
            AlbumTable.selectAll().count() shouldBe 1
            AlbumTable.selectAll().single()[AlbumTable.releaseDatePrecision] shouldBe "month"
            TrackTable.selectAll().count() shouldBe 2
            AlbumTrackTable.selectAll().count() shouldBe 2
            LabelTrackTable.selectAll().count() shouldBe 2
        }
    }

    "reads are side-effect free and knownTrackIsrcs returns empty for an unknown label" {
        val recorder = getBean<TrackRecorder>()
        val gateway = getBean<OurInfoGateway>()

        gateway.knownTrackIsrcs("unknown") shouldBe emptySet()
        gateway.getLabelBy("Unknown") shouldBe null
        gateway.getLabels() shouldBe emptySet()

        transaction {
            LabelTable.selectAll().count() shouldBe 0
            LabelAliasTable.selectAll().count() shouldBe 0
            LabelCopyrightTable.selectAll().count() shouldBe 0
        }

        val label = Label.seed(reportedLabel = "Monstercat", copyrights = setOf("℗ 2026 Monstercat"))
        val track = Track(name = "Surface", isrc = "CA5KR2600001", spotifyId = "spotify-track-1")
        recorder.record(label, setOf(album(id = "spotify-album-1", tracks = setOf(track))))

        val labelRows = transaction { LabelTable.selectAll().count() }
        val copyrightRows = transaction { LabelCopyrightTable.selectAll().count() }

        gateway.knownTrackIsrcs(label.canonicalName) shouldBe setOf(track.isrc)
        gateway.getLabelBy("Monstercat") shouldBe label
        gateway.getLabels() shouldBe setOf(label)

        transaction { LabelTable.selectAll().count() } shouldBe labelRows
        transaction { LabelCopyrightTable.selectAll().count() } shouldBe copyrightRows
    }

    "batch-loads label collections with a constant query count independent of label count" {
        val recorder = getBean<TrackRecorder>()
        val gateway = getBean<OurInfoGateway>()
        recorder.record(
            Label.seed(
                reportedLabel = "First Label",
                copyrights = setOf("first copyright"),
                ownerKeys = setOf("first owner"),
                artistIds = setOf("first artist"),
            ),
            emptySet(),
        )

        val oneLabelQueries = countQueries { gateway.getLabels() }

        recorder.record(
            Label.seed(
                reportedLabel = "Second Label",
                copyrights = setOf("second copyright"),
                ownerKeys = setOf("second owner"),
                artistIds = setOf("second artist"),
            ),
            emptySet(),
        )
        recorder.record(
            Label.seed(
                reportedLabel = "Third Label",
                copyrights = setOf("third copyright"),
                ownerKeys = setOf("third owner"),
                artistIds = setOf("third artist"),
            ),
            emptySet(),
        )

        val threeLabelQueries = countQueries { gateway.getLabels() }

        gateway.getLabels().size shouldBe 3
        oneLabelQueries shouldBe 5
        threeLabelQueries shouldBe oneLabelQueries
    }
})

private fun album(
    id: String,
    name: String = "Album $id",
    tracks: Set<Track>,
    releaseDate: String = "2026-12-01",
) = Album(
    albumId = id,
    name = name,
    releaseDate = ReleaseDate.parse(releaseDate),
    albumType = "album",
    tracks = tracks,
    reportedLabel = "Monstercat",
    ownerKeys = emptySet(),
    artistIds = emptySet(),
    artistNames = emptyList(),
)

private fun countQueries(block: () -> Unit): Int {
    var statements = 0
    val logger = object : SqlLogger {
        override fun log(context: StatementContext, transaction: Transaction) {
            statements++
        }
    }
    transaction {
        addLogger(logger)
        block()
    }
    return statements
}
