package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.PlaylistId
import com.rafaelfo.labelfollower.models.PlaylistSummary
import com.rafaelfo.labelfollower.models.SoundeoConfig
import com.rafaelfo.labelfollower.models.SoundeoConfigView
import com.rafaelfo.labelfollower.models.SoundeoPlaylistRef
import com.rafaelfo.labelfollower.models.toRef
import com.rafaelfo.labelfollower.usecases.error.DomainException
import com.rafaelfo.labelfollower.usecases.error.InsufficientScopeException
import com.rafaelfo.labelfollower.usecases.error.InvalidArgumentException
import com.rafaelfo.labelfollower.usecases.error.PermissionDeniedException
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import com.rafaelfo.labelfollower.usecases.error.UnauthenticatedException
import com.rafaelfo.labelfollower.usecases.error.UpstreamErrorException
import com.rafaelfo.labelfollower.usecases.error.UpstreamInvalidPayloadException
import org.springframework.stereotype.Service

@Service
class SoundeoChecker(
    private val soundeoCheckStore: SoundeoCheckStore,
    private val userInfoGateway: UserInfoGateway,
    private val authGateway: AuthGateway,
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
