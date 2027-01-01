package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Album
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.ReleaseDate
import com.rafaelfo.labelfollower.models.Track
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

class TrackRecorderTest : StringSpec({

    val ourInfoGateway = mockk<OurInfoGateway>()
    val trackRecordingGateway = mockk<TrackRecordingGateway>()
    val unitOfWork = RecordingUnitOfWork()
    val recorder = TrackRecorder(
        ourInfoGateway = ourInfoGateway,
        trackRecordingGateway = trackRecordingGateway,
        unitOfWork = unitOfWork,
    )
    val track1 = Track(name = "Track 1", isrc = "AABB12345678", spotifyId = "1")
    val track2 = Track(name = "Track 2", isrc = "CCDD12345678", spotifyId = "2")

    afterEach {
        clearMocks(ourInfoGateway, trackRecordingGateway)
        unitOfWork.reset()
    }

    "records the label and each discovered album inside one unit-of-work transaction" {
        val label = Label.seed("Monstercat")
        val album1 = album(id = "album-1", tracks = setOf(track1))
        val album2 = album(id = "album-2", tracks = setOf(track2))
        var labelRecordedInsideTransaction = false
        var albumsRecordedInsideTransaction = false
        every { ourInfoGateway.getLabelBy(label.canonicalName) } returns null
        every { trackRecordingGateway.recordLabel(any()) } answers {
            labelRecordedInsideTransaction = unitOfWork.active
        }
        every { trackRecordingGateway.recordAlbum(any(), any()) } answers {
            albumsRecordedInsideTransaction = unitOfWork.active
        }

        recorder.record(label, setOf(album1, album2))

        unitOfWork.transactions shouldBe 1
        labelRecordedInsideTransaction shouldBe true
        albumsRecordedInsideTransaction shouldBe true
        verify(exactly = 1) { trackRecordingGateway.recordLabel(label) }
        verify(exactly = 1) { trackRecordingGateway.recordAlbum(label.canonicalName, album1) }
        verify(exactly = 1) { trackRecordingGateway.recordAlbum(label.canonicalName, album2) }
    }

    "records run tracks that no longer appear in the current discovery inside the same transaction" {
        val label = Label.seed("Monstercat")
        var tracksRecordedInsideTransaction = false
        every { ourInfoGateway.getLabelBy(label.canonicalName) } returns null
        every { trackRecordingGateway.recordLabel(any()) } returns Unit
        every { trackRecordingGateway.recordTracks(any(), any()) } answers {
            tracksRecordedInsideTransaction = unitOfWork.active
        }

        recorder.record(label, emptySet(), setOf(track1))

        unitOfWork.transactions shouldBe 1
        tracksRecordedInsideTransaction shouldBe true
        verify(exactly = 1) { trackRecordingGateway.recordTracks(label.canonicalName, setOf(track1)) }
        verify(exactly = 0) { trackRecordingGateway.recordAlbum(any(), any()) }
    }

    "merges the stored label signature with the incoming label before recording" {
        val stored = Label.seed(
            "Monstercat",
            copyrights = setOf("stored copyright"),
            ownerKeys = setOf("monstercat"),
            artistIds = setOf("artist-1"),
        )
        val incoming = Label.seed(
            "Monstercat",
            copyrights = setOf("incoming copyright"),
            ownerKeys = setOf("new owner"),
            artistIds = setOf("artist-2"),
        ).copy(aliases = setOf("MONSTERCAT Records"))
        val expected = stored.copy(
            aliases = stored.aliases + incoming.aliases,
            ownerKeys = stored.ownerKeys + incoming.ownerKeys,
            artistIds = stored.artistIds + incoming.artistIds,
            copyrights = stored.copyrights + incoming.copyrights,
        )
        every { ourInfoGateway.getLabelBy(incoming.canonicalName) } returns stored
        every { trackRecordingGateway.recordLabel(any()) } returns Unit

        recorder.record(incoming, emptySet())

        verify(exactly = 1) { trackRecordingGateway.recordLabel(expected) }
    }

    "propagates a recording failure so the transaction rolls back" {
        val label = Label.seed("Monstercat")
        val failure = IllegalStateException("boom")
        every { ourInfoGateway.getLabelBy(label.canonicalName) } returns null
        every { trackRecordingGateway.recordLabel(any()) } throws failure

        shouldThrow<IllegalStateException> {
            recorder.record(label, setOf(album(id = "album-1", tracks = setOf(track1))))
        }

        unitOfWork.transactions shouldBe 1
        verify(exactly = 0) { trackRecordingGateway.recordAlbum(any(), any()) }
    }
})

private class RecordingUnitOfWork : UnitOfWork {

    var transactions = 0
        private set

    var active = false
        private set

    override fun <T> inTransaction(block: () -> T): T {
        transactions++
        active = true
        return try {
            block()
        } finally {
            active = false
        }
    }

    fun reset() {
        transactions = 0
        active = false
    }
}

private fun album(id: String, tracks: Set<Track>) = Album(
    albumId = id,
    name = "Album $id",
    releaseDate = ReleaseDate.parse("2026-12-01"),
    albumType = "album",
    tracks = tracks,
    reportedLabel = "Monstercat",
    ownerKeys = emptySet(),
    artistIds = emptySet(),
    artistNames = emptyList(),
)
