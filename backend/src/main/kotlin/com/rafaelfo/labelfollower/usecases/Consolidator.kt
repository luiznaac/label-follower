package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.NewReleases
import com.rafaelfo.labelfollower.models.PlaylistRun
import com.rafaelfo.labelfollower.models.PlaylistRunTrack
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.usecases.error.ConflictException
import com.rafaelfo.labelfollower.usecases.error.DomainException
import com.rafaelfo.labelfollower.usecases.error.ErrorDetails
import com.rafaelfo.labelfollower.usecases.error.PartialFailureException
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import com.rafaelfo.labelfollower.usecases.error.UnauthenticatedException
import com.rafaelfo.labelfollower.usecases.telemetry.TelemetryAttributes
import com.rafaelfo.labelfollower.usecases.telemetry.event
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

@Service
class Consolidator(
    private val ourInfoGateway: OurInfoGateway,
    private val labelIntrospector: LabelIntrospector,
    private val authGateway: AuthGateway,
    private val playlistRunGateway: PlaylistRunGateway,
    private val userPlaylistGateway: UserInfoGateway,
    private val trackRecorder: TrackRecorder,
    private val unitOfWork: UnitOfWork,
) {

    private val log = LoggerFactory.getLogger(Consolidator::class.java)

    fun consolidate(): List<ConsolidateOutcome> {
        if (!authGateway.isConnected()) {
            throw UnauthenticatedException()
        }
        authGateway.getFreshAccessToken()

        val labels = ourInfoGateway.getLabels().toList()
        val claimedRuns = claimOpenRuns(labels)
        val outcomes = try {
            labels.map { label -> consolidateLabel(label, claimedRuns[label.canonicalName]) }
        } catch (expected: ConflictException) {
            claimedRuns.values.forEach { playlistRunGateway.releaseClaim(it.id) }
            throw expected
        }
        if (outcomes.any { it.status == ConsolidateStatus.FAILED }) {
            throw PartialFailureException(outcomes)
        }
        return outcomes
    }

    private fun claimOpenRuns(labels: List<Label>): Map<String, PlaylistRun> {
        val openRuns = labels.mapNotNull { label ->
            playlistRunGateway.findOpenRun(label)?.let { label.canonicalName to it }
        }
        if (openRuns.any { (_, run) -> playlistRunGateway.isClaimLive(run) }) {
            throw ConflictException()
        }
        val candidates = openRuns.map { (key, run) ->
            key to (run to playlistRunGateway.claim(run.id))
        }
        val claimed = candidates.filter { (_, runAndClaim) -> runAndClaim.second }
        if (claimed.size != candidates.size) {
            claimed.forEach { (_, runAndClaim) -> playlistRunGateway.releaseClaim(runAndClaim.first.id) }
            throw ConflictException()
        }
        return claimed.associate { (key, runAndClaim) -> key to runAndClaim.first }
    }

    private fun consolidateLabel(label: Label, openRun: PlaylistRun?): ConsolidateOutcome {
        val context = LabelRunContext(
            label = label,
            resumed = openRun != null,
            runId = openRun?.id,
            playlistId = openRun?.playlistId,
        )
        val outcome = try {
            val existingTracks = openRun?.let { playlistRunGateway.getRunTracks(it.id) }.orEmpty()
            context.trackCount = existingTracks.size
            val discovery = labelIntrospector.discoverNewReleasesFrom(label)
            val runTracks = if (openRun != null) {
                resumeOpenRun(context, openRun, discovery)
            } else {
                startFreshRun(context, discovery.tracks)
            }
            if (runTracks == null) {
                context.outcome(ConsolidateStatus.NO_NEW_TRACKS)
            } else {
                completeRun(context, discovery, runTracks)
                context.outcome(ConsolidateStatus.SUCCEEDED)
            }
        } catch (expected: ConflictException) {
            context.releaseClaim()
            throw expected
        } catch (expected: Exception) {
            context.releaseClaim()
            context.outcome(ConsolidateStatus.FAILED, failureError(expected))
        }
        logOutcome(context, outcome)
        return outcome
    }

    private fun startFreshRun(context: LabelRunContext, tracks: Set<Track>): List<PlaylistRunTrack>? =
        if (tracks.isEmpty()) null else deliverWithLabelPlaylist(context, tracks, retryOn404 = true)

    private fun deliverWithLabelPlaylist(
        context: LabelRunContext,
        tracks: Set<Track>,
        retryOn404: Boolean,
    ): List<PlaylistRunTrack>? {
        val storedPlaylistId = context.labelPlaylistId
        val playlistId = storedPlaylistId ?: createPlaylist(context)
        return try {
            val run = playlistRunGateway.createRun(context.label, playlistId)
            context.runId = run.id
            context.playlistId = run.playlistId
            if (storedPlaylistId == null) {
                storeLabelPlaylist(context, playlistId)
            }
            context.stage = ConsolidateStage.PLAYLIST_ADD
            playlistRunGateway.appendTracks(run.id, tracks)
            val runTracks = playlistRunGateway.getRunTracks(run.id)
            context.trackCount = runTracks.size
            addMissingTracks(run.id, playlistId, runTracks, emptySet())
            runTracks
        } catch (expected: ResourceNotFoundException) {
            if (!retryOn404) {
                throw expected
            }
            recoverMissingLabelPlaylist(context, tracks)
        }
    }

    private fun storeLabelPlaylist(context: LabelRunContext, playlistId: String) {
        ourInfoGateway.setLabelPlaylistId(
            canonicalKey = context.label.canonicalName,
            playlistId = playlistId,
        )
        context.labelPlaylistId = playlistId
    }

    private fun recoverMissingLabelPlaylist(
        context: LabelRunContext,
        tracks: Set<Track>,
    ): List<PlaylistRunTrack>? {
        resetLabelPlaylist(context)
        return deliverWithLabelPlaylist(context, tracks, retryOn404 = false)
    }

    private fun resetLabelPlaylist(context: LabelRunContext) {
        context.runId?.let { playlistRunGateway.markRunFailed(it) }
        context.runId = null
        context.playlistId = null
        ourInfoGateway.clearLabelPlaylistId(context.label.canonicalName)
        context.labelPlaylistId = null
    }

    private fun createPlaylist(context: LabelRunContext): String {
        context.stage = ConsolidateStage.PLAYLIST_CREATE
        return userPlaylistGateway.createPlaylist(context.label)
    }

    private fun resumeOpenRun(
        context: LabelRunContext,
        openRun: PlaylistRun,
        discovery: NewReleases,
    ): List<PlaylistRunTrack>? {
        context.stage = ConsolidateStage.PLAYLIST_READ
        val playlistId = context.labelPlaylistId ?: openRun.playlistId
        val presentPlaylistIds = try {
            userPlaylistGateway.readPlaylistTrackIds(playlistId)
        } catch (expected: ResourceNotFoundException) {
            return abandonOpenRun(context, openRun, discovery.tracks)
        }
        if (context.labelPlaylistId == null) {
            storeLabelPlaylist(context, playlistId)
        }
        context.playlistId = playlistId
        context.stage = ConsolidateStage.PLAYLIST_ADD
        if (discovery.tracks.isNotEmpty()) {
            playlistRunGateway.appendTracks(openRun.id, discovery.tracks)
        }
        val runTracks = playlistRunGateway.getRunTracks(openRun.id)
        context.trackCount = runTracks.size
        return try {
            addMissingTracks(openRun.id, playlistId, runTracks, presentPlaylistIds)
            runTracks
        } catch (expected: ResourceNotFoundException) {
            abandonOpenRun(context, openRun, discovery.tracks)
        }
    }

    private fun abandonOpenRun(
        context: LabelRunContext,
        openRun: PlaylistRun,
        newlyDiscovered: Set<Track>,
    ): List<PlaylistRunTrack>? {
        context.runId = openRun.id
        resetLabelPlaylist(context)
        return startFreshRun(context, newlyDiscovered)
    }

    private fun addMissingTracks(
        runId: Int,
        playlistId: String,
        runTracks: List<PlaylistRunTrack>,
        presentPlaylistIds: Set<String>,
    ) {
        val missing = runTracks.map { it.track }.filterNot { it.spotifyId in presentPlaylistIds }.toSet()
        if (missing.isNotEmpty()) {
            userPlaylistGateway.addTracks(playlistId, missing)
        }
        val presentAfterAdd = presentPlaylistIds + missing.map { it.spotifyId }
        reconcileProgress(runId, runTracks, presentAfterAdd)
    }

    private fun reconcileProgress(
        runId: Int,
        runTracks: List<PlaylistRunTrack>,
        presentTrackIds: Set<String>,
    ) {
        for (runTrack in runTracks) {
            val added = runTrack.track.spotifyId in presentTrackIds
            if (runTrack.added != added) {
                playlistRunGateway.recordTrackProgress(
                    runId = runId,
                    isrc = runTrack.track.isrc,
                    added = added,
                )
            }
        }
    }

    private fun completeRun(
        context: LabelRunContext,
        discovery: NewReleases,
        runTracks: List<PlaylistRunTrack>,
    ) {
        val runId = context.runId ?: return
        context.stage = ConsolidateStage.RECORD
        val tracks = runTracks.map { it.track }.toSet()
        unitOfWork.inTransaction {
            trackRecorder.record(context.label, discovery.albums, tracks)
            playlistRunGateway.markRunComplete(runId)
        }
    }

    private fun logOutcome(context: LabelRunContext, outcome: ConsolidateOutcome) {
        val stage = outcome.failedStage ?: if (outcome.status == ConsolidateStatus.NO_NEW_TRACKS) {
            ConsolidateStage.DISCOVERY
        } else {
            ConsolidateStage.RECORD
        }
        log.event(
            TelemetryAttributes.LABELS_CONSOLIDATED,
            TelemetryAttributes.LABEL_NAME to outcome.label,
            TelemetryAttributes.CONSOLIDATION_STATUS to outcome.status.wireValue,
            TelemetryAttributes.CONSOLIDATION_STAGE to stage.wireValue,
            TelemetryAttributes.NEW_TRACKS_COUNT to outcome.newTrackCount,
            TelemetryAttributes.RUN_RESUMED to context.resumed,
            TelemetryAttributes.ERROR_TYPE to outcome.error?.code,
        )
    }

    private fun failureError(expected: Exception): ConsolidateOutcomeError {
        val code = (expected as? DomainException)?.code ?: TelemetryAttributes.DOMAIN_ERROR
        return ConsolidateOutcomeError(code = code, detail = ErrorDetails.detailFor(code))
    }

    private inner class LabelRunContext(
        val label: Label,
        val resumed: Boolean,
        var stage: ConsolidateStage = ConsolidateStage.DISCOVERY,
        var runId: Int? = null,
        var playlistId: String? = null,
        var trackCount: Int = 0,
        var labelPlaylistId: String? = label.playlistId,
    ) {

        fun outcome(status: ConsolidateStatus, error: ConsolidateOutcomeError? = null): ConsolidateOutcome =
            ConsolidateOutcome(
                label = label.displayName,
                status = status,
                newTrackCount = if (status == ConsolidateStatus.NO_NEW_TRACKS) 0 else trackCount,
                playlistId = playlistId,
                failedStage = if (status == ConsolidateStatus.FAILED) stage else null,
                error = error,
            )

        fun releaseClaim() {
            runId?.let { playlistRunGateway.releaseClaim(it) }
        }
    }
}
