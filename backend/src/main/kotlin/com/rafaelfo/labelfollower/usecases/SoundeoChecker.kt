package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.PlaylistId
import com.rafaelfo.labelfollower.models.PlaylistSummary
import com.rafaelfo.labelfollower.models.PlaylistTrack
import com.rafaelfo.labelfollower.models.SoundeoConfig
import com.rafaelfo.labelfollower.models.SoundeoConfigView
import com.rafaelfo.labelfollower.models.SoundeoOutcome
import com.rafaelfo.labelfollower.models.SoundeoPlaylistRef
import com.rafaelfo.labelfollower.models.SoundeoRun
import com.rafaelfo.labelfollower.models.SoundeoRunResult
import com.rafaelfo.labelfollower.models.SoundeoRunStatus
import com.rafaelfo.labelfollower.models.SoundeoTrackOutcome
import com.rafaelfo.labelfollower.models.toRef
import com.rafaelfo.labelfollower.usecases.error.ConflictException
import com.rafaelfo.labelfollower.usecases.error.DomainException
import com.rafaelfo.labelfollower.usecases.error.InsufficientScopeException
import com.rafaelfo.labelfollower.usecases.error.InvalidArgumentException
import com.rafaelfo.labelfollower.usecases.error.PermissionDeniedException
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import com.rafaelfo.labelfollower.usecases.error.SoundeoNotConfiguredException
import com.rafaelfo.labelfollower.usecases.error.SoundeoUnavailableException
import com.rafaelfo.labelfollower.usecases.error.UnauthenticatedException
import com.rafaelfo.labelfollower.usecases.error.UpstreamErrorException
import com.rafaelfo.labelfollower.usecases.error.UpstreamInvalidPayloadException
import org.springframework.stereotype.Service

@Service
class SoundeoChecker(
    private val soundeoCheckStore: SoundeoCheckStore,
    private val userInfoGateway: UserInfoGateway,
    private val authGateway: AuthGateway,
    private val catalogTrackLookup: CatalogTrackLookup,
    private val trackSearchGateway: TrackSearchGateway,
    private val soundeoCheckTelemetry: SoundeoCheckTelemetry,
) {

    fun config(): SoundeoConfigView {
        requirePlaylistRead()
        val stored = soundeoCheckStore.findConfig() ?: return SoundeoConfigView.unconfigured()
        return SoundeoConfigView.configured(
            source = resolveRef(stored.sourcePlaylistId),
            inSoundeo = resolveRef(stored.inSoundeoPlaylistId),
            notInSoundeo = resolveRef(stored.notInSoundeoPlaylistId),
        )
    }

    fun lookupPlaylist(rawPlaylistId: String): PlaylistSummary {
        requirePlaylistRead()
        val playlistId = PlaylistId.parse(rawPlaylistId, field = "playlistId")
        return userInfoGateway.getPlaylist(playlistId.value)
    }

    fun saveConfig(
        sourcePlaylistId: String,
        inSoundeoPlaylistId: String,
        notInSoundeoPlaylistId: String,
    ): SoundeoConfigView {
        requirePlaylistRead()
        val source = PlaylistId.parse(sourcePlaylistId, field = SOURCE_FIELD)
        val inSoundeo = PlaylistId.parse(inSoundeoPlaylistId, field = IN_SOUNDEO_FIELD)
        val notInSoundeo = PlaylistId.parse(notInSoundeoPlaylistId, field = NOT_IN_SOUNDEO_FIELD)
        duplicateField(source, inSoundeo, notInSoundeo)?.let { throw InvalidArgumentException(field = it) }
        val sourceSummary = resolveOrInvalid(source, SOURCE_FIELD)
        val inSoundeoSummary = resolveOrInvalid(inSoundeo, IN_SOUNDEO_FIELD)
        val notInSoundeoSummary = resolveOrInvalid(notInSoundeo, NOT_IN_SOUNDEO_FIELD)
        soundeoCheckStore.saveConfig(
            SoundeoConfig(
                sourcePlaylistId = source.value,
                inSoundeoPlaylistId = inSoundeo.value,
                notInSoundeoPlaylistId = notInSoundeo.value,
            )
        )
        return SoundeoConfigView.configured(
            source = sourceSummary.toRef(),
            inSoundeo = inSoundeoSummary.toRef(),
            notInSoundeo = notInSoundeoSummary.toRef(),
        )
    }

    fun runCheck(): SoundeoRunResult {
        requirePlaylistRead()
        val config = soundeoCheckStore.findConfig() ?: throw SoundeoNotConfiguredException()
        ensureNoLiveRun()
        trackSearchGateway.ensureAvailable()
        val run = claimOrCreateRun()
        return try {
            moveSourceTracks(run.id, config)
            soundeoCheckStore.markRunComplete(run.id)
            val outcomes = soundeoCheckStore.getRunOutcomes(run.id)
            val result = SoundeoRunResult.of(run.copy(status = SoundeoRunStatus.COMPLETE), outcomes)
            soundeoCheckTelemetry.recordCompleted(result)
            result
        } catch (expected: SoundeoUnavailableException) {
            soundeoCheckStore.markRunFailed(run.id)
            throw expected
        } catch (expected: PermissionDeniedException) {
            soundeoCheckStore.releaseClaim(run.id)
            throw InsufficientScopeException(expected)
        } catch (expected: Exception) {
            soundeoCheckStore.releaseClaim(run.id)
            throw expected
        }
    }

    fun latestRun(): SoundeoRunResult? {
        requirePlaylistRead()
        val snapshot = soundeoCheckStore.findLatestRun() ?: return null
        return SoundeoRunResult.of(snapshot.run, snapshot.outcomes)
    }

    private fun ensureNoLiveRun() {
        val open = soundeoCheckStore.findOpenRun() ?: return
        if (soundeoCheckStore.isClaimLive(open)) throw ConflictException()
    }

    private fun claimOrCreateRun(): SoundeoRun {
        val open = soundeoCheckStore.findOpenRun()
        if (open != null) {
            if (soundeoCheckStore.isClaimLive(open)) throw ConflictException()
            if (!soundeoCheckStore.claim(open.id)) throw ConflictException()
            return open.copy(claimedAt = null)
        }
        return soundeoCheckStore.createRun()
    }

    private fun moveSourceTracks(runId: Int, config: SoundeoConfig) {
        val existing = soundeoCheckStore.getRunOutcomes(runId).associateBy { it.spotifyId }
        val sourceTracks = userInfoGateway.getPlaylistTracks(config.sourcePlaylistId).distinctBy { it.spotifyId }
        val sourceIds = sourceTracks.map { it.spotifyId }.toSet()
        if (sourceTracks.isNotEmpty()) {
            val inSoundeoPresent = userInfoGateway.readPlaylistTrackIds(config.inSoundeoPlaylistId).toMutableSet()
            val notInSoundeoPresent =
                userInfoGateway.readPlaylistTrackIds(config.notInSoundeoPlaylistId).toMutableSet()
            for (track in sourceTracks) {
                val prior = existing[track.spotifyId]
                val classified = if (prior == null || prior.outcome == SoundeoOutcome.UNRESOLVED) {
                    classify(track).also { outcome -> soundeoCheckStore.recordOutcome(runId, outcome) }
                } else {
                    prior
                }
                if (classified.outcome == SoundeoOutcome.UNRESOLVED) continue
                moveTrack(
                    runId = runId,
                    config = config,
                    track = track,
                    classified = classified,
                    inSoundeoPresent = inSoundeoPresent,
                    notInSoundeoPresent = notInSoundeoPresent,
                )
            }
        }
        existing.values
            .filter { it.spotifyId !in sourceIds && !it.removedFromSource }
            .forEach { outcome ->
                soundeoCheckStore.recordOutcome(runId, outcome.copy(removedFromSource = true))
            }
    }

    private fun moveTrack(
        runId: Int,
        config: SoundeoConfig,
        track: PlaylistTrack,
        classified: SoundeoTrackOutcome,
        inSoundeoPresent: MutableSet<String>,
        notInSoundeoPresent: MutableSet<String>,
    ) {
        val destinationId: String
        val present: MutableSet<String>
        when (classified.outcome) {
            SoundeoOutcome.IN_SOUNDEO -> {
                destinationId = config.inSoundeoPlaylistId
                present = inSoundeoPresent
            }
            SoundeoOutcome.NOT_IN_SOUNDEO -> {
                destinationId = config.notInSoundeoPlaylistId
                present = notInSoundeoPresent
            }
            SoundeoOutcome.UNRESOLVED -> return
        }
        try {
            val addedNow = track.spotifyId !in present
            if (addedNow) {
                userInfoGateway.addTrackIds(destinationId, listOf(track.spotifyId))
                present += track.spotifyId
            }
            val added = classified.copy(
                addedToDestination = classified.addedToDestination || addedNow,
                removedFromSource = false,
            )
            soundeoCheckStore.recordOutcome(runId, added)
            userInfoGateway.removeTrackIds(config.sourcePlaylistId, listOf(track.spotifyId))
            soundeoCheckStore.recordOutcome(runId, added.copy(removedFromSource = true))
        } catch (expected: UnauthenticatedException) {
            throw expected
        } catch (expected: InsufficientScopeException) {
            throw expected
        } catch (expected: PermissionDeniedException) {
            throw expected
        } catch (expected: DomainException) {
            soundeoCheckStore.recordOutcome(
                runId,
                classified.copy(
                    outcome = SoundeoOutcome.UNRESOLVED,
                    reason = expected.code,
                    addedToDestination = track.spotifyId in present,
                    removedFromSource = false,
                ),
            )
        }
    }

    private fun classify(track: PlaylistTrack): SoundeoTrackOutcome = when (
        val lookup = catalogTrackLookup.lookup(track.name, track.artists)
    ) {
        is CatalogLookupOutcome.Found -> trackOutcome(track, SoundeoOutcome.IN_SOUNDEO)
            .copy(soundeoUrl = lookup.url)
        CatalogLookupOutcome.Miss -> trackOutcome(track, SoundeoOutcome.NOT_IN_SOUNDEO)
        is CatalogLookupOutcome.Unresolved -> trackOutcome(track, SoundeoOutcome.UNRESOLVED)
            .copy(reason = lookup.failure.wireValue)
    }

    private fun trackOutcome(track: PlaylistTrack, outcome: SoundeoOutcome) = SoundeoTrackOutcome(
        spotifyId = track.spotifyId,
        name = track.name,
        artists = track.artists,
        outcome = outcome,
        soundeoUrl = null,
        reason = null,
    )

    private fun requirePlaylistRead() {
        if (!authGateway.isConnected()) throw UnauthenticatedException()
        if (!authGateway.hasPlaylistReadScopes()) throw InsufficientScopeException()
    }

    private fun duplicateField(
        source: PlaylistId,
        inSoundeo: PlaylistId,
        notInSoundeo: PlaylistId,
    ): String? = when {
        inSoundeo == source -> IN_SOUNDEO_FIELD
        notInSoundeo == source || notInSoundeo == inSoundeo -> NOT_IN_SOUNDEO_FIELD
        else -> null
    }

    private fun resolveOrInvalid(playlistId: PlaylistId, field: String): PlaylistSummary = try {
        userInfoGateway.getPlaylist(playlistId.value)
    } catch (expected: DomainException) {
        when (expected) {
            is ResourceNotFoundException, is PermissionDeniedException ->
                throw InvalidArgumentException(field = field, cause = expected)
            else -> throw expected
        }
    }

    private fun resolveRef(playlistId: String): SoundeoPlaylistRef = try {
        userInfoGateway.getPlaylist(playlistId).toRef()
    } catch (expected: DomainException) {
        when (expected) {
            is ResourceNotFoundException,
            is PermissionDeniedException,
            is UpstreamErrorException,
            is UpstreamInvalidPayloadException,
            -> SoundeoPlaylistRef(id = playlistId, name = null, trackCount = null)
            else -> throw expected
        }
    }

    companion object {
        private const val SOURCE_FIELD = "sourcePlaylistId"
        private const val IN_SOUNDEO_FIELD = "inSoundeoPlaylistId"
        private const val NOT_IN_SOUNDEO_FIELD = "notInSoundeoPlaylistId"
    }
}
