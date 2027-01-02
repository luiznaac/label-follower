package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.PlaylistTrack
import com.rafaelfo.labelfollower.models.SoundeoConfig
import com.rafaelfo.labelfollower.models.SoundeoOutcome
import com.rafaelfo.labelfollower.models.SoundeoRun
import com.rafaelfo.labelfollower.models.SoundeoRunSnapshot
import com.rafaelfo.labelfollower.models.SoundeoRunStatus
import com.rafaelfo.labelfollower.models.SoundeoTrackOutcome
import com.rafaelfo.labelfollower.models.TrackSearchRow
import com.rafaelfo.labelfollower.usecases.error.ConflictException
import com.rafaelfo.labelfollower.usecases.error.InsufficientScopeException
import com.rafaelfo.labelfollower.usecases.error.PermissionDeniedException
import com.rafaelfo.labelfollower.usecases.error.SoundeoNotConfiguredException
import com.rafaelfo.labelfollower.usecases.error.SoundeoUnavailableException
import com.rafaelfo.labelfollower.usecases.error.UnauthenticatedException
import com.rafaelfo.labelfollower.usecases.error.UpstreamErrorException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.mockk.Runs
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import java.time.LocalDateTime

private val sourceId = "4pX2kL9sQe7mN1vT8wYb3C"
private val inSoundeoId = "7rB5nM3dF6hJ2kP9xQwZ4e"
private val notInSoundeoId = "2sW8cV4gT1yH6uJ3zXaN7m"

private val trackIn = PlaylistTrack("track-in", "One Night (Extended Mix)", listOf("Technogen"))
private val trackOut = PlaylistTrack("track-out", "Missing Song", listOf("Other Artist"))
private val trackUnresolved = PlaylistTrack("track-unresolved", "Broken Lookup", listOf("Broken Artist"))

class SoundeoCheckerRunTest : StringSpec({

    val store = FakeSoundeoStore()
    val userInfoGateway = mockk<UserInfoGateway>()
    val authGateway = mockk<AuthGateway>()
    val searchGateway = mockk<TrackSearchGateway>()
    val telemetry = mockk<SoundeoCheckTelemetry>()
    val checker = SoundeoChecker(
        soundeoCheckStore = store,
        userInfoGateway = userInfoGateway,
        authGateway = authGateway,
        catalogTrackLookup = CatalogTrackLookup(searchGateway),
        trackSearchGateway = searchGateway,
        soundeoCheckTelemetry = telemetry,
    )
    val events = mutableListOf<String>()

    fun stubSearch(baseTitle: String, artist: String, rows: List<TrackSearchRow>) {
        every { searchGateway.search(baseTitle, artist) } returns TrackSearchResult.Found(rows)
    }

    beforeTest {
        store.reset()
        store.saveConfig(SoundeoConfig(sourceId, inSoundeoId, notInSoundeoId))
        events.clear()
        every { authGateway.isConnected() } returns true
        every { authGateway.hasPlaylistReadScopes() } returns true
        every { searchGateway.ensureAvailable() } just Runs
        every { telemetry.recordCompleted(any()) } just Runs
        every { userInfoGateway.readPlaylistTrackIds(any()) } returns emptySet()
        every { userInfoGateway.addTrackIds(any(), any()) } answers {
            events += "add:${firstArg<String>()}:${secondArg<List<String>>().joinToString(",")}"
        }
        every { userInfoGateway.removeTrackIds(any(), any()) } answers {
            events += "remove:${firstArg<String>()}:${secondArg<List<String>>().joinToString(",")}"
        }
    }

    afterTest {
        clearMocks(authGateway, userInfoGateway, searchGateway, telemetry)
    }

    "classifies in and not-in tracks in one pass, adds before removing and persists the complete run" {
        every { userInfoGateway.getPlaylistTracks(sourceId) } returns listOf(trackIn, trackOut)
        stubSearch(
            "One Night",
            "Technogen",
            listOf(
                TrackSearchRow(
                    artistLine = "Technogen",
                    title = "One Night (Original Mix)",
                    url = "https://soundeo.example/track/1.html",
                ),
            ),
        )
        stubSearch("Missing Song", "Other Artist", emptyList())

        val result = checker.runCheck()

        result.status shouldBe SoundeoRunStatus.COMPLETE
        result.counts shouldBe com.rafaelfo.labelfollower.models.SoundeoRunCounts(
            inSoundeo = 1,
            notInSoundeo = 1,
            unresolved = 0,
        )
        val inOutcome = result.outcomes.single { it.spotifyId == "track-in" }
        inOutcome.outcome shouldBe SoundeoOutcome.IN_SOUNDEO
        inOutcome.name shouldBe "One Night (Extended Mix)"
        inOutcome.artists shouldBe listOf("Technogen")
        inOutcome.soundeoUrl shouldBe "https://soundeo.example/track/1.html"
        inOutcome.reason shouldBe null
        inOutcome.addedToDestination.shouldBeTrue()
        inOutcome.removedFromSource.shouldBeTrue()
        val outOutcome = result.outcomes.single { it.spotifyId == "track-out" }
        outOutcome.outcome shouldBe SoundeoOutcome.NOT_IN_SOUNDEO
        outOutcome.soundeoUrl shouldBe null
        events shouldContainExactly listOf(
            "add:$inSoundeoId:track-in",
            "remove:$sourceId:track-in",
            "add:$notInSoundeoId:track-out",
            "remove:$sourceId:track-out",
        )
        store.runs.single().status shouldBe SoundeoRunStatus.COMPLETE
        verify(exactly = 1) { telemetry.recordCompleted(result) }
    }

    "does not duplicate an add when the destination already contains the track and still preserves content" {
        every { userInfoGateway.getPlaylistTracks(sourceId) } returns listOf(trackIn)
        every { userInfoGateway.readPlaylistTrackIds(inSoundeoId) } returns setOf("track-in")
        stubSearch(
            "One Night",
            "Technogen",
            listOf(
                TrackSearchRow(
                    artistLine = "Technogen",
                    title = "One Night",
                    url = "https://soundeo.example/track/1.html",
                ),
            ),
        )

        val result = checker.runCheck()

        result.counts.inSoundeo shouldBe 1
        result.outcomes.single().addedToDestination shouldBe false
        events shouldContainExactly listOf("remove:$sourceId:track-in")
        verify(exactly = 0) { userInfoGateway.addTrackIds(any(), any()) }
    }

    "collapses duplicate source occurrences into one add and removes the track once" {
        every { userInfoGateway.getPlaylistTracks(sourceId) } returns listOf(trackIn, trackIn, trackOut)
        stubSearch(
            "One Night",
            "Technogen",
            listOf(
                TrackSearchRow(
                    artistLine = "Technogen",
                    title = "One Night",
                    url = "https://soundeo.example/track/1.html",
                ),
            ),
        )
        stubSearch("Missing Song", "Other Artist", emptyList())

        val result = checker.runCheck()

        result.outcomes.size shouldBe 2
        events.count { it == "add:$inSoundeoId:track-in" } shouldBe 1
        events.count { it == "remove:$sourceId:track-in" } shouldBe 1
    }

    "completes an empty source playlist successfully with zero outcomes" {
        every { userInfoGateway.getPlaylistTracks(sourceId) } returns emptyList()

        val result = checker.runCheck()

        result.status shouldBe SoundeoRunStatus.COMPLETE
        result.outcomes.shouldBeEmpty()
        result.counts shouldBe com.rafaelfo.labelfollower.models.SoundeoRunCounts(0, 0, 0)
        store.runs.single().status shouldBe SoundeoRunStatus.COMPLETE
        verify(exactly = 0) {
            userInfoGateway.readPlaylistTrackIds(any())
            userInfoGateway.addTrackIds(any(), any())
            userInfoGateway.removeTrackIds(any(), any())
        }
    }

    "leaves an unresolved track in the source and continues with the remaining tracks" {
        every { userInfoGateway.getPlaylistTracks(sourceId) } returns listOf(trackUnresolved, trackOut)
        every { searchGateway.search("Broken Lookup", "Broken Artist") } returns
            TrackSearchResult.Failed(TrackSearchFailure.UNPARSEABLE_PAGE)
        stubSearch("Missing Song", "Other Artist", emptyList())

        val result = checker.runCheck()

        val unresolved = result.outcomes.single { it.spotifyId == "track-unresolved" }
        unresolved.outcome shouldBe SoundeoOutcome.UNRESOLVED
        unresolved.reason shouldBe "unparseable_page"
        unresolved.soundeoUrl shouldBe null
        events shouldContainExactly listOf("add:$notInSoundeoId:track-out", "remove:$sourceId:track-out")
        result.counts.unresolved shouldBe 1
        result.counts.notInSoundeo shouldBe 1
    }

    "records a per-track move failure as unresolved and leaves it in the source" {
        every { userInfoGateway.getPlaylistTracks(sourceId) } returns listOf(trackIn, trackOut)
        every { userInfoGateway.addTrackIds(inSoundeoId, listOf("track-in")) } throws UpstreamErrorException()
        stubSearch(
            "One Night",
            "Technogen",
            listOf(
                TrackSearchRow(
                    artistLine = "Technogen",
                    title = "One Night",
                    url = "https://soundeo.example/track/1.html",
                ),
            ),
        )
        stubSearch("Missing Song", "Other Artist", emptyList())

        val result = checker.runCheck()

        val failed = result.outcomes.single { it.spotifyId == "track-in" }
        failed.outcome shouldBe SoundeoOutcome.UNRESOLVED
        failed.reason shouldBe "upstream_error"
        events shouldContainExactly listOf("add:$notInSoundeoId:track-out", "remove:$sourceId:track-out")
    }

    "does not add a failed track to the not-in-Soundeo destination and leaves its source entry intact" {
        every { userInfoGateway.getPlaylistTracks(sourceId) } returns listOf(trackOut)
        every { userInfoGateway.addTrackIds(notInSoundeoId, listOf("track-out")) } throws UpstreamErrorException()
        stubSearch("Missing Song", "Other Artist", emptyList())

        val result = checker.runCheck()

        val failed = result.outcomes.single()
        failed.outcome shouldBe SoundeoOutcome.UNRESOLVED
        failed.reason shouldBe "upstream_error"
        failed.addedToDestination shouldBe false
        failed.removedFromSource shouldBe false
        events.shouldBeEmpty()
        result.counts.unresolved shouldBe 1
    }

    "records a source remove failure after a successful add as unresolved and reconciles on retry" {
        val destinationTracks = mutableMapOf<String, MutableSet<String>>()
        every { userInfoGateway.readPlaylistTrackIds(any()) } answers {
            destinationTracks[firstArg()].orEmpty().toSet()
        }
        every { userInfoGateway.addTrackIds(any(), any()) } answers {
            events += "add:${firstArg<String>()}:${secondArg<List<String>>().joinToString(",")}"
            destinationTracks.getOrPut(firstArg()) { mutableSetOf() } += secondArg<List<String>>()
        }
        var failRemove = true
        every { userInfoGateway.removeTrackIds(any(), any()) } answers {
            events += "remove:${firstArg<String>()}:${secondArg<List<String>>().joinToString(",")}"
            if (failRemove) throw UpstreamErrorException()
        }
        every { userInfoGateway.getPlaylistTracks(sourceId) } returns listOf(trackIn)
        stubSearch(
            "One Night",
            "Technogen",
            listOf(
                TrackSearchRow(
                    artistLine = "Technogen",
                    title = "One Night",
                    url = "https://soundeo.example/track/1.html",
                ),
            ),
        )

        val first = checker.runCheck()

        val failed = first.outcomes.single()
        failed.outcome shouldBe SoundeoOutcome.UNRESOLVED
        failed.reason shouldBe "upstream_error"
        failed.addedToDestination shouldBe true
        failed.removedFromSource shouldBe false
        destinationTracks[inSoundeoId] shouldBe setOf("track-in")
        events shouldContainExactly listOf("add:$inSoundeoId:track-in", "remove:$sourceId:track-in")

        events.clear()
        failRemove = false

        val retry = checker.runCheck()

        retry.id shouldNotBe first.id
        retry.status shouldBe SoundeoRunStatus.COMPLETE
        val reconciled = retry.outcomes.single()
        reconciled.outcome shouldBe SoundeoOutcome.IN_SOUNDEO
        reconciled.removedFromSource.shouldBeTrue()
        destinationTracks[inSoundeoId] shouldBe setOf("track-in")
        events shouldContainExactly listOf("remove:$sourceId:track-in")
    }

    "retries an unresolved track left in the source on a rerun after the run completed" {
        every { userInfoGateway.getPlaylistTracks(sourceId) } returns listOf(trackUnresolved)
        every { searchGateway.search("Broken Lookup", "Broken Artist") } returnsMany listOf(
            TrackSearchResult.Failed(TrackSearchFailure.TRANSPORT_FAILURE),
            TrackSearchResult.Found(
                listOf(
                    TrackSearchRow(
                        artistLine = "Broken Artist",
                        title = "Broken Lookup",
                        url = "https://soundeo.example/track/9.html",
                    ),
                ),
            ),
        )

        val first = checker.runCheck()

        first.outcomes.single().outcome shouldBe SoundeoOutcome.UNRESOLVED
        first.outcomes.single().reason shouldBe "transport_failure"
        events.shouldBeEmpty()

        events.clear()

        val rerun = checker.runCheck()

        rerun.id shouldNotBe first.id
        rerun.status shouldBe SoundeoRunStatus.COMPLETE
        rerun.counts.inSoundeo shouldBe 1
        rerun.counts.unresolved shouldBe 0
        rerun.outcomes.single().outcome shouldBe SoundeoOutcome.IN_SOUNDEO
        rerun.outcomes.single().removedFromSource.shouldBeTrue()
        events shouldContainExactly listOf(
            "add:$inSoundeoId:track-unresolved",
            "remove:$sourceId:track-unresolved",
        )
    }

    "resumes an interrupted run, skipping moved tracks and finishing a half-moved one without duplicating" {
        val open = store.seedOpenRun(claimedAt = LocalDateTime.now().minusHours(3))
        val movedTrack = PlaylistTrack("track-moved", "Moved Song", listOf("Artist"))
        val halfTrack = PlaylistTrack("track-half", "Half Song", listOf("Artist"))
        store.recordOutcome(
            open.id,
            SoundeoTrackOutcome(
                spotifyId = movedTrack.spotifyId,
                name = movedTrack.name,
                artists = movedTrack.artists,
                outcome = SoundeoOutcome.IN_SOUNDEO,
                soundeoUrl = "https://soundeo.example/track/moved.html",
                reason = null,
                addedToDestination = true,
                removedFromSource = true,
            ),
        )
        store.recordOutcome(
            open.id,
            SoundeoTrackOutcome(
                spotifyId = halfTrack.spotifyId,
                name = halfTrack.name,
                artists = halfTrack.artists,
                outcome = SoundeoOutcome.IN_SOUNDEO,
                soundeoUrl = "https://soundeo.example/track/half.html",
                reason = null,
                addedToDestination = true,
                removedFromSource = false,
            ),
        )
        every { userInfoGateway.getPlaylistTracks(sourceId) } returns listOf(halfTrack)
        every { userInfoGateway.readPlaylistTrackIds(inSoundeoId) } returns setOf(
            movedTrack.spotifyId,
            halfTrack.spotifyId,
        )

        val result = checker.runCheck()

        result.id shouldBe open.id
        result.status shouldBe SoundeoRunStatus.COMPLETE
        result.counts.inSoundeo shouldBe 2
        result.outcomes.single { it.spotifyId == movedTrack.spotifyId }.removedFromSource.shouldBeTrue()
        result.outcomes.single { it.spotifyId == halfTrack.spotifyId }.removedFromSource.shouldBeTrue()
        events shouldContainExactly listOf("remove:$sourceId:track-half")
        verify(exactly = 0) {
            searchGateway.search(any(), any())
            userInfoGateway.addTrackIds(any(), any())
        }
    }

    "fails the run and releases the claim when the Spotify login expires during a move" {
        every { userInfoGateway.getPlaylistTracks(sourceId) } returns listOf(trackIn)
        every { userInfoGateway.addTrackIds(inSoundeoId, listOf("track-in")) } throws UnauthenticatedException()
        stubSearch(
            "One Night",
            "Technogen",
            listOf(
                TrackSearchRow(
                    artistLine = "Technogen",
                    title = "One Night",
                    url = "https://soundeo.example/track/1.html",
                ),
            ),
        )

        shouldThrow<UnauthenticatedException> { checker.runCheck() }

        events.shouldBeEmpty()
        val run = store.runs.single()
        run.status shouldBe SoundeoRunStatus.OPEN
        run.claimedAt shouldBe null
        verify(exactly = 0) { telemetry.recordCompleted(any()) }
    }

    "maps a forbidden Spotify move to the reconnect-prompting scope failure" {
        every { userInfoGateway.getPlaylistTracks(sourceId) } returns listOf(trackIn)
        every { userInfoGateway.addTrackIds(inSoundeoId, listOf("track-in")) } throws PermissionDeniedException()
        stubSearch(
            "One Night",
            "Technogen",
            listOf(
                TrackSearchRow(
                    artistLine = "Technogen",
                    title = "One Night",
                    url = "https://soundeo.example/track/1.html",
                ),
            ),
        )

        shouldThrow<InsufficientScopeException> { checker.runCheck() }

        events.shouldBeEmpty()
        val run = store.runs.single()
        run.status shouldBe SoundeoRunStatus.OPEN
        run.claimedAt shouldBe null
    }

    "rejects a run while a live run claim is in flight with a conflict before touching Soundeo" {
        store.seedOpenRun(claimedAt = LocalDateTime.now())
        every { searchGateway.ensureAvailable() } throws SoundeoUnavailableException()

        shouldThrow<ConflictException> { checker.runCheck() }

        verify(exactly = 0) {
            searchGateway.ensureAvailable()
            userInfoGateway.getPlaylistTracks(any())
            searchGateway.search(any(), any())
        }
    }

    "reclaims a stale claim and resumes the open run idempotently" {
        val stale = store.seedOpenRun(claimedAt = LocalDateTime.now().minusHours(3))
        store.recordOutcome(
            stale.id,
            SoundeoTrackOutcome(
                spotifyId = "track-in",
                name = trackIn.name,
                artists = trackIn.artists,
                outcome = SoundeoOutcome.IN_SOUNDEO,
                soundeoUrl = "https://soundeo.example/track/1.html",
                reason = null,
                addedToDestination = true,
                removedFromSource = false,
            ),
        )
        every { userInfoGateway.getPlaylistTracks(sourceId) } returns listOf(trackIn)
        every { userInfoGateway.readPlaylistTrackIds(inSoundeoId) } returns setOf("track-in")

        val result = checker.runCheck()

        result.id shouldBe stale.id
        result.status shouldBe SoundeoRunStatus.COMPLETE
        result.outcomes.single().removedFromSource.shouldBeTrue()
        events shouldContainExactly listOf("remove:$sourceId:track-in")
        verify(exactly = 0) { searchGateway.search(any(), any()) }
    }

    "retries a previously unresolved outcome when resuming a stale run" {
        val stale = store.seedOpenRun(claimedAt = LocalDateTime.now().minusHours(3))
        store.recordOutcome(
            stale.id,
            SoundeoTrackOutcome(
                spotifyId = "track-in",
                name = trackIn.name,
                artists = trackIn.artists,
                outcome = SoundeoOutcome.UNRESOLVED,
                soundeoUrl = null,
                reason = "transport_failure",
                addedToDestination = false,
                removedFromSource = false,
            ),
        )
        every { userInfoGateway.getPlaylistTracks(sourceId) } returns listOf(trackIn)
        stubSearch(
            "One Night",
            "Technogen",
            listOf(
                TrackSearchRow(
                    artistLine = "Technogen",
                    title = "One Night",
                    url = "https://soundeo.example/track/1.html",
                ),
            ),
        )

        val result = checker.runCheck()

        result.id shouldBe stale.id
        val outcome = result.outcomes.single()
        outcome.outcome shouldBe SoundeoOutcome.IN_SOUNDEO
        outcome.reason shouldBe null
        events shouldContainExactly listOf(
            "add:$inSoundeoId:track-in",
            "remove:$sourceId:track-in",
        )
    }

    "rejects an unconfigured run with a bounded configure-first error before touching Soundeo" {
        store.reset()

        shouldThrow<SoundeoNotConfiguredException> { checker.runCheck() }

        verify(exactly = 0) {
            searchGateway.ensureAvailable()
            userInfoGateway.getPlaylistTracks(any())
        }
    }

    "rejects an unauthenticated run and a run missing the playlist read scope" {
        every { authGateway.isConnected() } returns false
        shouldThrow<UnauthenticatedException> { checker.runCheck() }

        every { authGateway.isConnected() } returns true
        every { authGateway.hasPlaylistReadScopes() } returns false
        shouldThrow<InsufficientScopeException> { checker.runCheck() }

        verify(exactly = 0) {
            searchGateway.ensureAvailable()
            store.findConfig()
        }
    }

    "propagates a run-level Soundeo unavailability before creating a run or touching playlists" {
        every { searchGateway.ensureAvailable() } throws SoundeoUnavailableException()

        shouldThrow<SoundeoUnavailableException> { checker.runCheck() }

        verify(exactly = 0) { userInfoGateway.getPlaylistTracks(any()) }
        store.runs.shouldBeEmpty()
    }

    "returns the latest persisted run result with counts and null when no run exists yet" {
        checker.latestRun() shouldBe null

        val run = store.seedCompleteRun(
            listOf(
                outcome("a", SoundeoOutcome.IN_SOUNDEO),
                outcome("b", SoundeoOutcome.NOT_IN_SOUNDEO),
                outcome("c", SoundeoOutcome.UNRESOLVED),
            ),
        )

        val latest = checker.latestRun()
        latest?.id shouldBe run.id
        latest?.counts shouldBe com.rafaelfo.labelfollower.models.SoundeoRunCounts(1, 1, 1)
        latest?.outcomes?.size shouldBe 3
    }

    "reads the latest run only when connected with the playlist read scope" {
        every { authGateway.isConnected() } returns false

        shouldThrow<UnauthenticatedException> { checker.latestRun() }
    }
})

private class FakeSoundeoStore : SoundeoCheckStore {
    var config: SoundeoConfig? = null
    val runs = mutableListOf<SoundeoRun>()
    private val outcomes = mutableMapOf<Int, LinkedHashMap<String, SoundeoTrackOutcome>>()
    private var nextId = 1

    fun reset() {
        config = null
        runs.clear()
        outcomes.clear()
        nextId = 1
    }

    fun seedOpenRun(claimedAt: LocalDateTime): SoundeoRun {
        val run = SoundeoRun(nextId++, SoundeoRunStatus.OPEN, claimedAt)
        runs += run
        outcomes[run.id] = linkedMapOf()
        return run
    }

    fun seedCompleteRun(resultOutcomes: List<SoundeoTrackOutcome>): SoundeoRun {
        val run = SoundeoRun(nextId++, SoundeoRunStatus.COMPLETE, null)
        runs += run
        outcomes[run.id] = LinkedHashMap(resultOutcomes.associateBy { it.spotifyId })
        return run
    }

    override fun findConfig(): SoundeoConfig? = config

    override fun saveConfig(config: SoundeoConfig): SoundeoConfig {
        this.config = config
        return config
    }

    override fun findOpenRun(): SoundeoRun? = runs.lastOrNull { it.status == SoundeoRunStatus.OPEN }

    override fun isClaimLive(run: SoundeoRun): Boolean =
        run.claimedAt?.isAfter(LocalDateTime.now().minusHours(2)) ?: false

    override fun claim(runId: Int): Boolean {
        val run = runs.firstOrNull { it.id == runId && it.status == SoundeoRunStatus.OPEN } ?: return false
        if (isClaimLive(run)) return false
        replace(run.copy(claimedAt = LocalDateTime.now()))
        return true
    }

    override fun releaseClaim(runId: Int) {
        runs.firstOrNull { it.id == runId }?.let { replace(it.copy(claimedAt = null)) }
    }

    override fun createRun(): SoundeoRun {
        if (findOpenRun() != null) throw ConflictException()
        val run = SoundeoRun(nextId++, SoundeoRunStatus.OPEN, LocalDateTime.now())
        runs += run
        outcomes[run.id] = linkedMapOf()
        return run
    }

    override fun recordOutcome(runId: Int, outcome: SoundeoTrackOutcome) {
        outcomes.getOrPut(runId) { linkedMapOf() }[outcome.spotifyId] = outcome
    }

    override fun markRunComplete(runId: Int) = finish(runId, SoundeoRunStatus.COMPLETE)

    override fun markRunFailed(runId: Int) = finish(runId, SoundeoRunStatus.FAILED)

    override fun getRunOutcomes(runId: Int): List<SoundeoTrackOutcome> =
        outcomes[runId]?.values?.toList().orEmpty()

    override fun findLatestRun(): SoundeoRunSnapshot? =
        runs.lastOrNull()?.let { SoundeoRunSnapshot(it, getRunOutcomes(it.id)) }

    private fun finish(runId: Int, status: SoundeoRunStatus) {
        val run = runs.first { it.id == runId }
        replace(run.copy(status = status, claimedAt = null))
    }

    private fun replace(updated: SoundeoRun) {
        val index = runs.indexOfFirst { it.id == updated.id }
        runs[index] = updated
    }
}

private fun outcome(spotifyId: String, outcome: SoundeoOutcome) = SoundeoTrackOutcome(
    spotifyId = spotifyId,
    name = spotifyId,
    artists = listOf("Artist"),
    outcome = outcome,
    soundeoUrl = if (outcome == SoundeoOutcome.IN_SOUNDEO) "https://soundeo.example/track/$spotifyId.html" else null,
    reason = if (outcome == SoundeoOutcome.UNRESOLVED) "unparseable_page" else null,
)
