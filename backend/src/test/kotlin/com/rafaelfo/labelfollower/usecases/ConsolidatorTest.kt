package com.rafaelfo.labelfollower.usecases

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.rafaelfo.labelfollower.models.Album
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.NewReleases
import com.rafaelfo.labelfollower.models.PlaylistRun
import com.rafaelfo.labelfollower.models.PlaylistRunStatus
import com.rafaelfo.labelfollower.models.PlaylistRunTrack
import com.rafaelfo.labelfollower.models.ReleaseDate
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.usecases.error.ConflictException
import com.rafaelfo.labelfollower.usecases.error.PartialFailureException
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import com.rafaelfo.labelfollower.usecases.error.UnauthenticatedException
import com.rafaelfo.labelfollower.usecases.error.UpstreamErrorException
import com.rafaelfo.labelfollower.usecases.telemetry.TelemetryAttributes
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.Runs
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import org.slf4j.LoggerFactory

class ConsolidatorTest : StringSpec({

    val ourInfoGateway = mockk<OurInfoGateway>()
    val labelIntrospector = mockk<LabelIntrospector>()
    val authGateway = mockk<AuthGateway>()
    val playlistRunGateway = mockk<PlaylistRunGateway>()
    val userPlaylistGateway = mockk<UserInfoGateway>()
    val trackRecorder = mockk<TrackRecorder>()
    val unitOfWork = TestUnitOfWork()
    val consolidator = Consolidator(
        ourInfoGateway = ourInfoGateway,
        labelIntrospector = labelIntrospector,
        authGateway = authGateway,
        playlistRunGateway = playlistRunGateway,
        userPlaylistGateway = userPlaylistGateway,
        trackRecorder = trackRecorder,
        unitOfWork = unitOfWork,
    )

    val labelA = Label.seed("Label A")
    val labelB = Label.seed("Label B")
    val trackA = Track(name = "Track A", isrc = "AABB12345678", spotifyId = "spot-a")
    val trackOld = Track(name = "Track Old", isrc = "OLD123456789", spotifyId = "spot-old")
    val trackNew = Track(name = "Track New", isrc = "NEW123456789", spotifyId = "spot-new")
    val albumA = album(id = "album-a", tracks = setOf(trackA))
    val albumNew = album(id = "album-new", tracks = setOf(trackNew))
    val discoveryA = NewReleases(albums = setOf(albumA), tracks = setOf(trackA))
    val emptyDiscovery = NewReleases(albums = emptySet(), tracks = emptySet())

    beforeTest {
        every { authGateway.isConnected() } returns true
        every { authGateway.getFreshAccessToken() } returns "secret-token"
        every { playlistRunGateway.findOpenRun(any()) } returns null
        every { playlistRunGateway.isClaimLive(any()) } returns false
        every { playlistRunGateway.claim(any()) } returns true
        every { playlistRunGateway.releaseClaim(any()) } just Runs
        every { playlistRunGateway.appendTracks(any(), any()) } just Runs
        every { playlistRunGateway.recordTrackProgress(any(), any(), any()) } just Runs
        every { playlistRunGateway.markRunComplete(any()) } just Runs
        every { playlistRunGateway.markRunFailed(any()) } just Runs
        every { ourInfoGateway.setLabelPlaylistId(any(), any()) } just Runs
        every { ourInfoGateway.clearLabelPlaylistId(any()) } just Runs
        every { userPlaylistGateway.addTracks(any(), any()) } just Runs
        every { trackRecorder.record(any(), any(), any()) } just Runs
        unitOfWork.reset()
    }

    afterTest {
        clearMocks(
            ourInfoGateway,
            labelIntrospector,
            authGateway,
            playlistRunGateway,
            userPlaylistGateway,
            trackRecorder,
        )
    }

    "fails fast with 401 when no Spotify account is connected" {
        every { authGateway.isConnected() } returns false

        shouldThrow<UnauthenticatedException> {
            consolidator.consolidate()
        }

        verify(exactly = 0) {
            authGateway.getFreshAccessToken()
            ourInfoGateway.getLabels()
            labelIntrospector.discoverNewReleasesFrom(any())
            userPlaylistGateway.createPlaylist(any())
        }
    }

    "obtains a fresh access token before walking any label" {
        val callOrder = mutableListOf<String>()
        every { authGateway.isConnected() } answers {
            callOrder += "connected"
            true
        }
        every { authGateway.getFreshAccessToken() } answers {
            callOrder += "token"
            "secret-token"
        }
        every { ourInfoGateway.getLabels() } answers {
            callOrder += "labels"
            linkedSetOf()
        }

        consolidator.consolidate() shouldBe emptyList()

        callOrder shouldContainExactly listOf("connected", "token", "labels")
    }

    "returns no outcomes for zero followed labels" {
        every { ourInfoGateway.getLabels() } returns emptySet()

        consolidator.consolidate() shouldBe emptyList()

        verify(exactly = 0) {
            labelIntrospector.discoverNewReleasesFrom(any())
            userPlaylistGateway.createPlaylist(any())
        }
    }

    "returns a top-level conflict without reading any label when an open run has a live claim" {
        val liveRun = run(id = 7, playlistId = "playlist-7")
        every { ourInfoGateway.getLabels() } returns linkedSetOf(labelA, labelB)
        every { playlistRunGateway.findOpenRun(labelA) } returns liveRun
        every { playlistRunGateway.isClaimLive(liveRun) } returns true

        shouldThrow<ConflictException> {
            consolidator.consolidate()
        }

        verify(exactly = 0) {
            labelIntrospector.discoverNewReleasesFrom(any())
            userPlaylistGateway.createPlaylist(any())
            playlistRunGateway.claim(any())
        }
    }

    "releases claims already taken when a later open-run claim loses a race" {
        val runA = run(id = 7, playlistId = "playlist-7")
        val runB = run(id = 8, playlistId = "playlist-8")
        every { ourInfoGateway.getLabels() } returns linkedSetOf(labelA, labelB)
        every { playlistRunGateway.findOpenRun(labelA) } returns runA
        every { playlistRunGateway.findOpenRun(labelB) } returns runB
        every { playlistRunGateway.claim(7) } returns true
        every { playlistRunGateway.claim(8) } returns false

        shouldThrow<ConflictException> {
            consolidator.consolidate()
        }

        verify(exactly = 1) { playlistRunGateway.releaseClaim(7) }
        verify(exactly = 0) {
            playlistRunGateway.releaseClaim(8)
            labelIntrospector.discoverNewReleasesFrom(any())
        }
    }

    "returns a top-level conflict when creating a run races with another open run" {
        val runB = run(id = 8, playlistId = "playlist-8")
        every { ourInfoGateway.getLabels() } returns linkedSetOf(labelA, labelB)
        every { playlistRunGateway.findOpenRun(labelB) } returns runB
        every { labelIntrospector.discoverNewReleasesFrom(labelA) } returns discoveryA
        every { userPlaylistGateway.createPlaylist(labelA) } returns "playlist-1"
        every { playlistRunGateway.createRun(labelA, "playlist-1") } throws ConflictException()

        shouldThrow<ConflictException> {
            consolidator.consolidate()
        }

        verify(exactly = 1) { playlistRunGateway.releaseClaim(8) }
        verify(exactly = 0) {
            labelIntrospector.discoverNewReleasesFrom(labelB)
            playlistRunGateway.markRunComplete(any())
        }
    }

    "starts a fresh playlist and run for a label with new tracks in step order" {
        val createdRun = run(id = 10, playlistId = "playlist-1")
        val inTransaction = mutableListOf<String>()
        every { ourInfoGateway.getLabels() } returns linkedSetOf(labelA)
        every { labelIntrospector.discoverNewReleasesFrom(labelA) } returns discoveryA
        every { userPlaylistGateway.createPlaylist(labelA) } returns "playlist-1"
        every { playlistRunGateway.createRun(labelA, "playlist-1") } returns createdRun
        every { playlistRunGateway.getRunTracks(10) } returns listOf(runTrack(trackA, added = false))
        every { trackRecorder.record(labelA, setOf(albumA), setOf(trackA)) } answers {
            inTransaction += "record:${unitOfWork.active}"
        }
        every { playlistRunGateway.markRunComplete(10) } answers {
            inTransaction += "complete:${unitOfWork.active}"
        }

        val outcomes = consolidator.consolidate()

        outcomes shouldBe listOf(
            ConsolidateOutcome(
                label = "Label A",
                status = ConsolidateStatus.SUCCEEDED,
                newTrackCount = 1,
                playlistId = "playlist-1",
                failedStage = null,
                error = null,
            ),
        )
        verifyOrder {
            labelIntrospector.discoverNewReleasesFrom(labelA)
            userPlaylistGateway.createPlaylist(labelA)
            playlistRunGateway.createRun(labelA, "playlist-1")
            ourInfoGateway.setLabelPlaylistId(canonicalKey = labelA.canonicalName, playlistId = "playlist-1")
            playlistRunGateway.appendTracks(10, setOf(trackA))
            userPlaylistGateway.addTracks("playlist-1", setOf(trackA))
            playlistRunGateway.recordTrackProgress(10, trackA.isrc, true)
        }
        inTransaction shouldBe listOf("record:true", "complete:true")
        unitOfWork.transactions shouldBe 1
        verify(exactly = 0) {
            playlistRunGateway.releaseClaim(any())
            playlistRunGateway.claim(any())
        }
    }

    "returns no_new_tracks without touching playlists when no run is open and discovery is empty" {
        every { ourInfoGateway.getLabels() } returns linkedSetOf(labelA)
        every { labelIntrospector.discoverNewReleasesFrom(labelA) } returns emptyDiscovery

        val outcomes = consolidator.consolidate()

        outcomes shouldBe listOf(
            ConsolidateOutcome(
                label = "Label A",
                status = ConsolidateStatus.NO_NEW_TRACKS,
                newTrackCount = 0,
                playlistId = null,
                failedStage = null,
                error = null,
            ),
        )
        verify(exactly = 0) {
            userPlaylistGateway.createPlaylist(any())
            playlistRunGateway.createRun(any(), any())
            userPlaylistGateway.addTracks(any(), any())
            trackRecorder.record(any(), any(), any())
            playlistRunGateway.markRunComplete(any())
        }
    }

    "resumes an open run, reconciles against the playlist read, appends newly discovered tracks and completes" {
        val openRun = run(id = 7, playlistId = "playlist-7")
        val existingRunTrack = runTrack(trackOld, added = true)
        val discoveredTrack = runTrack(trackNew, added = false)
        every { ourInfoGateway.getLabels() } returns linkedSetOf(labelA)
        every { playlistRunGateway.findOpenRun(labelA) } returns openRun
        every { labelIntrospector.discoverNewReleasesFrom(labelA) } returns NewReleases(
            albums = setOf(albumNew),
            tracks = setOf(trackNew),
        )
        every { playlistRunGateway.getRunTracks(7) } returnsMany listOf(
            listOf(existingRunTrack),
            listOf(existingRunTrack, discoveredTrack),
        )
        every { userPlaylistGateway.readPlaylistTrackIds("playlist-7") } returns setOf("spot-old")

        val outcomes = consolidator.consolidate()

        outcomes shouldBe listOf(
            ConsolidateOutcome(
                label = "Label A",
                status = ConsolidateStatus.SUCCEEDED,
                newTrackCount = 2,
                playlistId = "playlist-7",
                failedStage = null,
                error = null,
            ),
        )
        verifyOrder {
            playlistRunGateway.claim(7)
            playlistRunGateway.getRunTracks(7)
            labelIntrospector.discoverNewReleasesFrom(labelA)
            userPlaylistGateway.readPlaylistTrackIds("playlist-7")
            playlistRunGateway.appendTracks(7, setOf(trackNew))
            playlistRunGateway.getRunTracks(7)
            userPlaylistGateway.addTracks("playlist-7", setOf(trackNew))
            playlistRunGateway.recordTrackProgress(7, trackNew.isrc, true)
            trackRecorder.record(labelA, setOf(albumNew), setOf(trackOld, trackNew))
            playlistRunGateway.markRunComplete(7)
        }
        verify(exactly = 0) {
            userPlaylistGateway.createPlaylist(any())
            playlistRunGateway.createRun(any(), any())
            playlistRunGateway.releaseClaim(any())
            playlistRunGateway.markRunFailed(any())
        }
        unitOfWork.transactions shouldBe 1
    }

    "resumes an open run even when discovery yields no new tracks and never reports no_new_tracks" {
        val openRun = run(id = 7, playlistId = "playlist-7")
        val existingRunTrack = runTrack(trackOld, added = true)
        every { ourInfoGateway.getLabels() } returns linkedSetOf(labelA)
        every { playlistRunGateway.findOpenRun(labelA) } returns openRun
        every { labelIntrospector.discoverNewReleasesFrom(labelA) } returns emptyDiscovery
        every { playlistRunGateway.getRunTracks(7) } returns listOf(existingRunTrack)
        every { userPlaylistGateway.readPlaylistTrackIds("playlist-7") } returns setOf("spot-old")

        val outcomes = consolidator.consolidate()

        outcomes shouldBe listOf(
            ConsolidateOutcome(
                label = "Label A",
                status = ConsolidateStatus.SUCCEEDED,
                newTrackCount = 1,
                playlistId = "playlist-7",
                failedStage = null,
                error = null,
            ),
        )
        verify(exactly = 0) {
            playlistRunGateway.appendTracks(any(), any())
            userPlaylistGateway.addTracks(any(), any())
        }
        verify(exactly = 1) {
            playlistRunGateway.claim(7)
            trackRecorder.record(labelA, emptySet(), setOf(trackOld))
            playlistRunGateway.markRunComplete(7)
        }
    }

    "fails only the failing label and continues with the remaining labels in walk order" {
        every { ourInfoGateway.getLabels() } returns linkedSetOf(labelA, labelB)
        every { labelIntrospector.discoverNewReleasesFrom(labelA) } throws UpstreamErrorException()
        every { labelIntrospector.discoverNewReleasesFrom(labelB) } returns
            NewReleases(albums = setOf(albumA), tracks = setOf(trackA))
        every { userPlaylistGateway.createPlaylist(labelB) } returns "playlist-b"
        every { playlistRunGateway.createRun(labelB, "playlist-b") } returns run(id = 20, playlistId = "playlist-b")
        every { playlistRunGateway.getRunTracks(20) } returns listOf(runTrack(trackA, added = false))

        val outcomes = shouldThrow<PartialFailureException> {
            consolidator.consolidate()
        }.outcomes

        outcomes shouldBe listOf(
            ConsolidateOutcome(
                label = "Label A",
                status = ConsolidateStatus.FAILED,
                newTrackCount = 0,
                playlistId = null,
                failedStage = ConsolidateStage.DISCOVERY,
                error = ConsolidateOutcomeError(
                    code = TelemetryAttributes.UPSTREAM_ERROR,
                    detail = "The upstream service failed to respond.",
                ),
            ),
            ConsolidateOutcome(
                label = "Label B",
                status = ConsolidateStatus.SUCCEEDED,
                newTrackCount = 1,
                playlistId = "playlist-b",
                failedStage = null,
                error = null,
            ),
        )
        verify(exactly = 1) {
            userPlaylistGateway.createPlaylist(labelB)
            playlistRunGateway.markRunComplete(20)
        }
        verify(exactly = 0) {
            userPlaylistGateway.createPlaylist(labelA)
        }
    }

    "reports the resumed playlist and run tracks when discovery fails on an open run" {
        val openRun = run(id = 7, playlistId = "playlist-7")
        every { ourInfoGateway.getLabels() } returns linkedSetOf(labelA)
        every { playlistRunGateway.findOpenRun(labelA) } returns openRun
        every { playlistRunGateway.getRunTracks(7) } returns listOf(runTrack(trackOld, added = true))
        every { labelIntrospector.discoverNewReleasesFrom(labelA) } throws UpstreamErrorException()

        val outcomes = shouldThrow<PartialFailureException> {
            consolidator.consolidate()
        }.outcomes

        outcomes shouldBe listOf(
            ConsolidateOutcome(
                label = "Label A",
                status = ConsolidateStatus.FAILED,
                newTrackCount = 1,
                playlistId = "playlist-7",
                failedStage = ConsolidateStage.DISCOVERY,
                error = ConsolidateOutcomeError(
                    code = TelemetryAttributes.UPSTREAM_ERROR,
                    detail = "The upstream service failed to respond.",
                ),
            ),
        )
        verify(exactly = 1) { playlistRunGateway.releaseClaim(7) }
        verify(exactly = 0) {
            userPlaylistGateway.readPlaylistTrackIds(any())
            userPlaylistGateway.addTracks(any(), any())
        }
    }

    "reuses the stored label playlist on a fresh run without creating a new one" {
        val labelWithPlaylist = labelA.copy(playlistId = "playlist-stored")
        val storedRun = run(id = 11, playlistId = "playlist-stored")
        every { ourInfoGateway.getLabels() } returns linkedSetOf(labelWithPlaylist)
        every { labelIntrospector.discoverNewReleasesFrom(labelWithPlaylist) } returns discoveryA
        every { playlistRunGateway.createRun(labelWithPlaylist, "playlist-stored") } returns storedRun
        every { playlistRunGateway.getRunTracks(11) } returns listOf(runTrack(trackA, added = false))

        val outcomes = consolidator.consolidate()

        outcomes shouldBe listOf(
            ConsolidateOutcome(
                label = "Label A",
                status = ConsolidateStatus.SUCCEEDED,
                newTrackCount = 1,
                playlistId = "playlist-stored",
                failedStage = null,
                error = null,
            ),
        )
        verifyOrder {
            labelIntrospector.discoverNewReleasesFrom(labelWithPlaylist)
            playlistRunGateway.createRun(labelWithPlaylist, "playlist-stored")
            playlistRunGateway.appendTracks(11, setOf(trackA))
            userPlaylistGateway.addTracks("playlist-stored", setOf(trackA))
            playlistRunGateway.recordTrackProgress(11, trackA.isrc, true)
        }
        verify(exactly = 0) {
            userPlaylistGateway.createPlaylist(any())
            ourInfoGateway.setLabelPlaylistId(any(), any())
            ourInfoGateway.clearLabelPlaylistId(any())
        }
    }

    "leaves a stored label playlist untouched when a label has no new tracks" {
        val labelWithPlaylist = labelA.copy(playlistId = "playlist-stored")
        every { ourInfoGateway.getLabels() } returns linkedSetOf(labelWithPlaylist)
        every { labelIntrospector.discoverNewReleasesFrom(labelWithPlaylist) } returns emptyDiscovery

        val outcomes = consolidator.consolidate()

        outcomes shouldBe listOf(
            ConsolidateOutcome(
                label = "Label A",
                status = ConsolidateStatus.NO_NEW_TRACKS,
                newTrackCount = 0,
                playlistId = null,
                failedStage = null,
                error = null,
            ),
        )
        verify(exactly = 0) {
            userPlaylistGateway.createPlaylist(any())
            userPlaylistGateway.readPlaylistTrackIds(any())
            userPlaylistGateway.addTracks(any(), any())
            ourInfoGateway.setLabelPlaylistId(any(), any())
            ourInfoGateway.clearLabelPlaylistId(any())
            playlistRunGateway.createRun(any(), any())
        }
    }

    "resumes an open run against the label playlist from the label record" {
        val labelWithPlaylist = labelA.copy(playlistId = "playlist-label")
        val openRun = run(id = 7, playlistId = "playlist-label")
        val existingRunTrack = runTrack(trackOld, added = true)
        val discoveredTrack = runTrack(trackNew, added = false)
        every { ourInfoGateway.getLabels() } returns linkedSetOf(labelWithPlaylist)
        every { playlistRunGateway.findOpenRun(labelWithPlaylist) } returns openRun
        every { labelIntrospector.discoverNewReleasesFrom(labelWithPlaylist) } returns NewReleases(
            albums = setOf(albumNew),
            tracks = setOf(trackNew),
        )
        every { playlistRunGateway.getRunTracks(7) } returnsMany listOf(
            listOf(existingRunTrack),
            listOf(existingRunTrack, discoveredTrack),
        )
        every { userPlaylistGateway.readPlaylistTrackIds("playlist-label") } returns setOf("spot-old")

        val outcomes = consolidator.consolidate()

        outcomes shouldBe listOf(
            ConsolidateOutcome(
                label = "Label A",
                status = ConsolidateStatus.SUCCEEDED,
                newTrackCount = 2,
                playlistId = "playlist-label",
                failedStage = null,
                error = null,
            ),
        )
        verifyOrder {
            userPlaylistGateway.readPlaylistTrackIds("playlist-label")
            playlistRunGateway.appendTracks(7, setOf(trackNew))
            userPlaylistGateway.addTracks("playlist-label", setOf(trackNew))
            playlistRunGateway.recordTrackProgress(7, trackNew.isrc, true)
        }
        verify(exactly = 0) {
            userPlaylistGateway.createPlaylist(any())
            ourInfoGateway.setLabelPlaylistId(any(), any())
            ourInfoGateway.clearLabelPlaylistId(any())
        }
    }

    "adopts the open run playlist on the label record when resuming without a stored playlist" {
        val openRun = run(id = 7, playlistId = "playlist-7")
        val existingRunTrack = runTrack(trackOld, added = true)
        val discoveredTrack = runTrack(trackNew, added = false)
        every { ourInfoGateway.getLabels() } returns linkedSetOf(labelA)
        every { playlistRunGateway.findOpenRun(labelA) } returns openRun
        every { labelIntrospector.discoverNewReleasesFrom(labelA) } returns NewReleases(
            albums = setOf(albumNew),
            tracks = setOf(trackNew),
        )
        every { playlistRunGateway.getRunTracks(7) } returnsMany listOf(
            listOf(existingRunTrack),
            listOf(existingRunTrack, discoveredTrack),
        )
        every { userPlaylistGateway.readPlaylistTrackIds("playlist-7") } returns setOf("spot-old")

        val outcomes = consolidator.consolidate()

        outcomes shouldBe listOf(
            ConsolidateOutcome(
                label = "Label A",
                status = ConsolidateStatus.SUCCEEDED,
                newTrackCount = 2,
                playlistId = "playlist-7",
                failedStage = null,
                error = null,
            ),
        )
        verify(exactly = 1) {
            ourInfoGateway.setLabelPlaylistId(
                canonicalKey = labelA.canonicalName,
                playlistId = "playlist-7",
            )
        }
    }

    "recreates the label playlist when appending to it during an open run resume returns 404" {
        val labelWithPlaylist = labelA.copy(playlistId = "playlist-label")
        val openRun = run(id = 7, playlistId = "playlist-label")
        val freshRun = run(id = 8, playlistId = "playlist-new")
        every { ourInfoGateway.getLabels() } returns linkedSetOf(labelWithPlaylist)
        every { playlistRunGateway.findOpenRun(labelWithPlaylist) } returns openRun
        every { labelIntrospector.discoverNewReleasesFrom(labelWithPlaylist) } returns NewReleases(
            albums = setOf(albumNew),
            tracks = setOf(trackNew),
        )
        every { playlistRunGateway.getRunTracks(7) } returnsMany listOf(
            listOf(runTrack(trackOld, added = true)),
            listOf(runTrack(trackOld, added = true), runTrack(trackNew, added = false)),
        )
        every { userPlaylistGateway.readPlaylistTrackIds("playlist-label") } returns setOf("spot-old")
        every { userPlaylistGateway.addTracks("playlist-label", setOf(trackNew)) } throws
            ResourceNotFoundException()
        every { userPlaylistGateway.createPlaylist(labelWithPlaylist) } returns "playlist-new"
        every { playlistRunGateway.createRun(labelWithPlaylist, "playlist-new") } returns freshRun
        every { playlistRunGateway.getRunTracks(8) } returns listOf(runTrack(trackNew, added = false))

        val outcomes = consolidator.consolidate()

        outcomes shouldBe listOf(
            ConsolidateOutcome(
                label = "Label A",
                status = ConsolidateStatus.SUCCEEDED,
                newTrackCount = 1,
                playlistId = "playlist-new",
                failedStage = null,
                error = null,
            ),
        )
        verifyOrder {
            playlistRunGateway.markRunFailed(7)
            ourInfoGateway.clearLabelPlaylistId(labelWithPlaylist.canonicalName)
            userPlaylistGateway.createPlaylist(labelWithPlaylist)
            playlistRunGateway.createRun(labelWithPlaylist, "playlist-new")
            ourInfoGateway.setLabelPlaylistId(
                canonicalKey = labelWithPlaylist.canonicalName,
                playlistId = "playlist-new",
            )
            playlistRunGateway.appendTracks(8, setOf(trackNew))
            userPlaylistGateway.addTracks("playlist-new", setOf(trackNew))
            playlistRunGateway.recordTrackProgress(8, trackNew.isrc, true)
            playlistRunGateway.markRunComplete(8)
        }
        verify(exactly = 0) {
            playlistRunGateway.appendTracks(8, match { it.any { track -> track == trackOld } })
            userPlaylistGateway.addTracks("playlist-new", match { it.any { track -> track == trackOld } })
        }
    }

    "recreates the label playlist when appending to it on a fresh run returns 404" {
        val labelWithPlaylist = labelA.copy(playlistId = "playlist-gone")
        val goneRun = run(id = 12, playlistId = "playlist-gone")
        val freshRun = run(id = 13, playlistId = "playlist-new")
        every { ourInfoGateway.getLabels() } returns linkedSetOf(labelWithPlaylist)
        every { labelIntrospector.discoverNewReleasesFrom(labelWithPlaylist) } returns discoveryA
        every { playlistRunGateway.createRun(labelWithPlaylist, "playlist-gone") } returns goneRun
        every { playlistRunGateway.getRunTracks(12) } returns listOf(runTrack(trackA, added = false))
        every { userPlaylistGateway.addTracks("playlist-gone", setOf(trackA)) } throws ResourceNotFoundException()
        every { userPlaylistGateway.createPlaylist(labelWithPlaylist) } returns "playlist-new"
        every { playlistRunGateway.createRun(labelWithPlaylist, "playlist-new") } returns freshRun
        every { playlistRunGateway.getRunTracks(13) } returns listOf(runTrack(trackA, added = false))

        val outcomes = consolidator.consolidate()

        outcomes shouldBe listOf(
            ConsolidateOutcome(
                label = "Label A",
                status = ConsolidateStatus.SUCCEEDED,
                newTrackCount = 1,
                playlistId = "playlist-new",
                failedStage = null,
                error = null,
            ),
        )
        verifyOrder {
            playlistRunGateway.createRun(labelWithPlaylist, "playlist-gone")
            playlistRunGateway.appendTracks(12, setOf(trackA))
            userPlaylistGateway.addTracks("playlist-gone", setOf(trackA))
            playlistRunGateway.markRunFailed(12)
            ourInfoGateway.clearLabelPlaylistId(labelWithPlaylist.canonicalName)
            userPlaylistGateway.createPlaylist(labelWithPlaylist)
            playlistRunGateway.createRun(labelWithPlaylist, "playlist-new")
            ourInfoGateway.setLabelPlaylistId(
                canonicalKey = labelWithPlaylist.canonicalName,
                playlistId = "playlist-new",
            )
            playlistRunGateway.appendTracks(13, setOf(trackA))
            userPlaylistGateway.addTracks("playlist-new", setOf(trackA))
            playlistRunGateway.recordTrackProgress(13, trackA.isrc, true)
            playlistRunGateway.markRunComplete(13)
        }
    }

    "fails at playlist_add after recreating the label playlist when the fresh append also fails" {
        val labelWithPlaylist = labelA.copy(playlistId = "playlist-gone")
        val goneRun = run(id = 12, playlistId = "playlist-gone")
        val freshRun = run(id = 13, playlistId = "playlist-new")
        every { ourInfoGateway.getLabels() } returns linkedSetOf(labelWithPlaylist)
        every { labelIntrospector.discoverNewReleasesFrom(labelWithPlaylist) } returns discoveryA
        every { playlistRunGateway.createRun(labelWithPlaylist, "playlist-gone") } returns goneRun
        every { playlistRunGateway.getRunTracks(12) } returns listOf(runTrack(trackA, added = false))
        every { userPlaylistGateway.addTracks("playlist-gone", setOf(trackA)) } throws ResourceNotFoundException()
        every { userPlaylistGateway.createPlaylist(labelWithPlaylist) } returns "playlist-new"
        every { playlistRunGateway.createRun(labelWithPlaylist, "playlist-new") } returns freshRun
        every { playlistRunGateway.getRunTracks(13) } returns listOf(runTrack(trackA, added = false))
        every { userPlaylistGateway.addTracks("playlist-new", setOf(trackA)) } throws UpstreamErrorException()

        val outcomes = shouldThrow<PartialFailureException> {
            consolidator.consolidate()
        }.outcomes

        outcomes shouldBe listOf(
            ConsolidateOutcome(
                label = "Label A",
                status = ConsolidateStatus.FAILED,
                newTrackCount = 1,
                playlistId = "playlist-new",
                failedStage = ConsolidateStage.PLAYLIST_ADD,
                error = ConsolidateOutcomeError(
                    code = TelemetryAttributes.UPSTREAM_ERROR,
                    detail = "The upstream service failed to respond.",
                ),
            ),
        )
        verify(exactly = 1) { playlistRunGateway.releaseClaim(13) }
        verify(exactly = 0) {
            playlistRunGateway.releaseClaim(12)
            playlistRunGateway.markRunComplete(13)
            trackRecorder.record(any(), any(), any())
        }
    }

    "fails a label at playlist_create without a playlist id" {
        every { ourInfoGateway.getLabels() } returns linkedSetOf(labelA)
        every { labelIntrospector.discoverNewReleasesFrom(labelA) } returns discoveryA
        every { userPlaylistGateway.createPlaylist(labelA) } throws UpstreamErrorException()

        val outcomes = shouldThrow<PartialFailureException> {
            consolidator.consolidate()
        }.outcomes

        outcomes shouldBe listOf(
            ConsolidateOutcome(
                label = "Label A",
                status = ConsolidateStatus.FAILED,
                newTrackCount = 0,
                playlistId = null,
                failedStage = ConsolidateStage.PLAYLIST_CREATE,
                error = ConsolidateOutcomeError(
                    code = TelemetryAttributes.UPSTREAM_ERROR,
                    detail = "The upstream service failed to respond.",
                ),
            ),
        )
        verify(exactly = 0) {
            playlistRunGateway.createRun(any(), any())
            playlistRunGateway.releaseClaim(any())
            trackRecorder.record(any(), any(), any())
        }
    }

    "fails a label at playlist_add while keeping its playlist id and track count and releasing the claim" {
        every { ourInfoGateway.getLabels() } returns linkedSetOf(labelA)
        every { labelIntrospector.discoverNewReleasesFrom(labelA) } returns discoveryA
        every { userPlaylistGateway.createPlaylist(labelA) } returns "playlist-1"
        every { playlistRunGateway.createRun(labelA, "playlist-1") } returns run(id = 10, playlistId = "playlist-1")
        every { playlistRunGateway.getRunTracks(10) } returns listOf(runTrack(trackA, added = false))
        every { userPlaylistGateway.addTracks("playlist-1", setOf(trackA)) } throws UpstreamErrorException()

        val outcomes = shouldThrow<PartialFailureException> {
            consolidator.consolidate()
        }.outcomes

        outcomes shouldBe listOf(
            ConsolidateOutcome(
                label = "Label A",
                status = ConsolidateStatus.FAILED,
                newTrackCount = 1,
                playlistId = "playlist-1",
                failedStage = ConsolidateStage.PLAYLIST_ADD,
                error = ConsolidateOutcomeError(
                    code = TelemetryAttributes.UPSTREAM_ERROR,
                    detail = "The upstream service failed to respond.",
                ),
            ),
        )
        verify(exactly = 1) { playlistRunGateway.releaseClaim(10) }
        verify(exactly = 0) {
            playlistRunGateway.markRunComplete(10)
            playlistRunGateway.markRunFailed(10)
            trackRecorder.record(any(), any(), any())
        }
    }

    "fails a resumed label at playlist_read with its existing playlist id and releases the claim" {
        val openRun = run(id = 7, playlistId = "playlist-7")
        every { ourInfoGateway.getLabels() } returns linkedSetOf(labelA)
        every { playlistRunGateway.findOpenRun(labelA) } returns openRun
        every { labelIntrospector.discoverNewReleasesFrom(labelA) } returns discoveryA
        every { playlistRunGateway.getRunTracks(7) } returns listOf(runTrack(trackOld, added = true))
        every { userPlaylistGateway.readPlaylistTrackIds("playlist-7") } throws UpstreamErrorException()

        val outcomes = shouldThrow<PartialFailureException> {
            consolidator.consolidate()
        }.outcomes

        outcomes shouldBe listOf(
            ConsolidateOutcome(
                label = "Label A",
                status = ConsolidateStatus.FAILED,
                newTrackCount = 1,
                playlistId = "playlist-7",
                failedStage = ConsolidateStage.PLAYLIST_READ,
                error = ConsolidateOutcomeError(
                    code = TelemetryAttributes.UPSTREAM_ERROR,
                    detail = "The upstream service failed to respond.",
                ),
            ),
        )
        verify(exactly = 1) { playlistRunGateway.releaseClaim(7) }
        verify(exactly = 0) {
            playlistRunGateway.appendTracks(any(), any())
            userPlaylistGateway.addTracks(any(), any())
            playlistRunGateway.markRunFailed(7)
            playlistRunGateway.markRunComplete(7)
        }
    }

    "recreates the label playlist when resuming finds it gone and adds only newly discovered tracks" {
        val labelWithPlaylist = labelA.copy(playlistId = "playlist-gone")
        val openRun = run(id = 7, playlistId = "playlist-gone")
        val newRun = run(id = 8, playlistId = "playlist-new")
        every { ourInfoGateway.getLabels() } returns linkedSetOf(labelWithPlaylist)
        every { playlistRunGateway.findOpenRun(labelWithPlaylist) } returns openRun
        every { labelIntrospector.discoverNewReleasesFrom(labelWithPlaylist) } returns NewReleases(
            albums = setOf(albumNew),
            tracks = setOf(trackNew),
        )
        every { playlistRunGateway.getRunTracks(7) } returns listOf(runTrack(trackOld, added = true))
        every { userPlaylistGateway.readPlaylistTrackIds("playlist-gone") } throws ResourceNotFoundException()
        every { userPlaylistGateway.createPlaylist(labelWithPlaylist) } returns "playlist-new"
        every { playlistRunGateway.createRun(labelWithPlaylist, "playlist-new") } returns newRun
        every { playlistRunGateway.getRunTracks(8) } returns listOf(runTrack(trackNew, added = false))

        val outcomes = consolidator.consolidate()

        outcomes shouldBe listOf(
            ConsolidateOutcome(
                label = "Label A",
                status = ConsolidateStatus.SUCCEEDED,
                newTrackCount = 1,
                playlistId = "playlist-new",
                failedStage = null,
                error = null,
            ),
        )
        verifyOrder {
            playlistRunGateway.markRunFailed(7)
            ourInfoGateway.clearLabelPlaylistId(labelWithPlaylist.canonicalName)
            userPlaylistGateway.createPlaylist(labelWithPlaylist)
            playlistRunGateway.createRun(labelWithPlaylist, "playlist-new")
            ourInfoGateway.setLabelPlaylistId(
                canonicalKey = labelWithPlaylist.canonicalName,
                playlistId = "playlist-new",
            )
            playlistRunGateway.appendTracks(8, setOf(trackNew))
            userPlaylistGateway.addTracks("playlist-new", setOf(trackNew))
            playlistRunGateway.recordTrackProgress(8, trackNew.isrc, true)
            trackRecorder.record(labelWithPlaylist, setOf(albumNew), setOf(trackNew))
            playlistRunGateway.markRunComplete(8)
        }
        verify(exactly = 0) {
            playlistRunGateway.releaseClaim(7)
            playlistRunGateway.releaseClaim(8)
            playlistRunGateway.appendTracks(any(), match { it.any { track -> track == trackOld } })
            userPlaylistGateway.addTracks(any(), match { it.any { track -> track == trackOld } })
        }
    }

    "leaves the run open on a recording failure and the next attempt reconciles, adds nothing and completes" {
        val pendingRun = run(id = 10, playlistId = "playlist-1")
        val pendingTrack = runTrack(trackA, added = false)
        val addedTrack = runTrack(trackA, added = true)
        var recordAttempts = 0
        every { ourInfoGateway.getLabels() } returns linkedSetOf(labelA)
        every { labelIntrospector.discoverNewReleasesFrom(labelA) } returns discoveryA
        every { userPlaylistGateway.createPlaylist(labelA) } returns "playlist-1"
        every { playlistRunGateway.createRun(labelA, "playlist-1") } returns pendingRun
        every { playlistRunGateway.findOpenRun(labelA) } returns null andThen pendingRun
        every { playlistRunGateway.getRunTracks(10) } returnsMany listOf(
            listOf(pendingTrack),
            listOf(addedTrack),
            listOf(addedTrack),
        )
        every { trackRecorder.record(labelA, setOf(albumA), setOf(trackA)) } answers {
            recordAttempts++
            if (recordAttempts == 1) {
                throw UpstreamErrorException()
            }
        }
        every { userPlaylistGateway.readPlaylistTrackIds("playlist-1") } returns setOf("spot-a")

        val firstAttempt = shouldThrow<PartialFailureException> {
            consolidator.consolidate()
        }.outcomes

        firstAttempt shouldBe listOf(
            ConsolidateOutcome(
                label = "Label A",
                status = ConsolidateStatus.FAILED,
                newTrackCount = 1,
                playlistId = "playlist-1",
                failedStage = ConsolidateStage.RECORD,
                error = ConsolidateOutcomeError(
                    code = TelemetryAttributes.UPSTREAM_ERROR,
                    detail = "The upstream service failed to respond.",
                ),
            ),
        )
        verify(exactly = 1) { playlistRunGateway.releaseClaim(10) }
        verify(exactly = 0) { playlistRunGateway.markRunComplete(10) }

        val secondAttempt = consolidator.consolidate()

        secondAttempt shouldBe listOf(
            ConsolidateOutcome(
                label = "Label A",
                status = ConsolidateStatus.SUCCEEDED,
                newTrackCount = 1,
                playlistId = "playlist-1",
                failedStage = null,
                error = null,
            ),
        )
        verify(exactly = 1) {
            userPlaylistGateway.createPlaylist(labelA)
            playlistRunGateway.createRun(labelA, "playlist-1")
            userPlaylistGateway.addTracks("playlist-1", setOf(trackA))
            playlistRunGateway.claim(10)
            playlistRunGateway.markRunComplete(10)
        }
    }

    "emits per-label telemetry with status, stage, count, resumed flag and bounded error code" {
        val context = LoggerFactory.getILoggerFactory() as LoggerContext
        val logger = context.getLogger(Consolidator::class.java) as Logger
        val events = ListAppender<ILoggingEvent>()
        events.context = context
        events.start()
        logger.addAppender(events)
        logger.level = Level.DEBUG
        try {
            val openRun = run(id = 7, playlistId = "playlist-7")
            every { ourInfoGateway.getLabels() } returns linkedSetOf(labelA, labelB)
            every { playlistRunGateway.findOpenRun(labelA) } returns openRun
            every { labelIntrospector.discoverNewReleasesFrom(labelA) } returns emptyDiscovery
            every { playlistRunGateway.getRunTracks(7) } returns listOf(runTrack(trackOld, added = true))
            every { userPlaylistGateway.readPlaylistTrackIds("playlist-7") } returns setOf("spot-old")
            every { labelIntrospector.discoverNewReleasesFrom(labelB) } returns discoveryA
            every { userPlaylistGateway.createPlaylist(labelB) } returns "playlist-b"
            every { playlistRunGateway.createRun(labelB, "playlist-b") } returns run(id = 8, playlistId = "playlist-b")
            every { playlistRunGateway.getRunTracks(8) } returns listOf(runTrack(trackA, added = false))
            every { userPlaylistGateway.addTracks("playlist-b", setOf(trackA)) } throws UpstreamErrorException()

            shouldThrow<PartialFailureException> {
                consolidator.consolidate()
            }

            events.list.size shouldBe 2
            val succeeded = events.list[0].mdcPropertyMap
            succeeded[TelemetryAttributes.EVENT_NAME] shouldBe TelemetryAttributes.LABELS_CONSOLIDATED
            succeeded["label.name"] shouldBe "Label A"
            succeeded["consolidation.status"] shouldBe "succeeded"
            succeeded["consolidation.stage"] shouldBe "record"
            succeeded["new_tracks.count"] shouldBe "1"
            succeeded["run.resumed"] shouldBe "true"
            succeeded[TelemetryAttributes.ERROR_TYPE] shouldBe null

            val failed = events.list[1].mdcPropertyMap
            failed["label.name"] shouldBe "Label B"
            failed["consolidation.status"] shouldBe "failed"
            failed["consolidation.stage"] shouldBe "playlist_add"
            failed["new_tracks.count"] shouldBe "1"
            failed["run.resumed"] shouldBe "false"
            failed[TelemetryAttributes.ERROR_TYPE] shouldBe TelemetryAttributes.UPSTREAM_ERROR

            events.list.forEach { event ->
                val values = event.mdcPropertyMap.values.joinToString(" ")
                values.contains("secret-token") shouldBe false
            }
        } finally {
            logger.detachAppender(events)
        }
    }
})

private class TestUnitOfWork : UnitOfWork {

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

private fun run(id: Int, playlistId: String) = PlaylistRun(
    id = id,
    playlistId = playlistId,
    status = PlaylistRunStatus.OPEN,
    claimedAt = null,
)

private fun runTrack(track: Track, added: Boolean) = PlaylistRunTrack(
    track = track,
    added = added,
)

private fun album(id: String, tracks: Set<Track>) = Album(
    albumId = id,
    name = "Album $id",
    releaseDate = ReleaseDate.parse("2026-12-01"),
    albumType = "album",
    tracks = tracks,
    reportedLabel = "Label 1",
    ownerKeys = emptySet(),
    artistIds = emptySet(),
    artistNames = emptyList(),
)
