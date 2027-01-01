package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.PlaylistRef
import com.rafaelfo.labelfollower.models.SoundeoConfig
import com.rafaelfo.labelfollower.usecases.error.InsufficientScopeException
import com.rafaelfo.labelfollower.usecases.error.InvalidArgumentException
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import com.rafaelfo.labelfollower.usecases.error.UnauthenticatedException
import com.rafaelfo.labelfollower.usecases.error.UpstreamErrorException
import com.rafaelfo.labelfollower.usecases.error.UpstreamInvalidPayloadException
import org.springframework.stereotype.Service

data class SoundeoPlaylistView(
    val id: String,
    val name: String?,
    val trackCount: Int?,
)

data class SoundeoConfigView(
    val configured: Boolean,
    val source: SoundeoPlaylistView?,
    val inSoundeo: SoundeoPlaylistView?,
    val notInSoundeo: SoundeoPlaylistView?,
)

data class SoundeoConfigCommand(
    val sourcePlaylistId: String,
    val inSoundeoPlaylistId: String,
    val notInSoundeoPlaylistId: String,
)

@Service
class SoundeoChecker(
    private val authGateway: AuthGateway,
    private val userInfoGateway: UserInfoGateway,
    private val configStore: SoundeoConfigStore,
) {

    fun getConfig(): SoundeoConfigView {
        requireSpotifyReadAccess()
        val config = configStore.find()
            ?: return SoundeoConfigView(
                configured = false,
                source = null,
                inSoundeo = null,
                notInSoundeo = null,
            )
        return SoundeoConfigView(
            configured = true,
            source = resolveStored(config.sourcePlaylistId),
            inSoundeo = resolveStored(config.inSoundeoPlaylistId),
            notInSoundeo = resolveStored(config.notInSoundeoPlaylistId),
        )
    }

    fun lookupPlaylist(rawPlaylistId: String): PlaylistRef {
        requireSpotifyReadAccess()
        val playlistId = validatePlaylistId(rawPlaylistId, field = null)
        return userInfoGateway.findPlaylist(playlistId)
    }

    fun saveConfig(command: SoundeoConfigCommand): SoundeoConfigView {
        requireSpotifyReadAccess()
        val sourceId = validatePlaylistId(command.sourcePlaylistId, FIELD_SOURCE)
        val inSoundeoId = validatePlaylistId(command.inSoundeoPlaylistId, FIELD_IN_SOUNDEO)
        val notInSoundeoId = validatePlaylistId(command.notInSoundeoPlaylistId, FIELD_NOT_IN_SOUNDEO)
        requireDistinct(
            sourceId = sourceId,
            inSoundeoId = inSoundeoId,
            notInSoundeoId = notInSoundeoId,
        )

        val source = resolveForSave(sourceId, FIELD_SOURCE)
        val inSoundeo = resolveForSave(inSoundeoId, FIELD_IN_SOUNDEO)
        val notInSoundeo = resolveForSave(notInSoundeoId, FIELD_NOT_IN_SOUNDEO)

        configStore.save(
            SoundeoConfig(
                sourcePlaylistId = sourceId,
                inSoundeoPlaylistId = inSoundeoId,
                notInSoundeoPlaylistId = notInSoundeoId,
            ),
        )
        return SoundeoConfigView(
            configured = true,
            source = source.toView(),
            inSoundeo = inSoundeo.toView(),
            notInSoundeo = notInSoundeo.toView(),
        )
    }

    private fun requireSpotifyReadAccess() {
        if (!authGateway.isConnected()) {
            throw UnauthenticatedException()
        }
        authGateway.getFreshAccessToken()
        if (!authGateway.hasPlaylistReadScopes()) {
            throw InsufficientScopeException()
        }
    }

    private fun validatePlaylistId(raw: String, field: String?): String {
        val playlistId = raw.trim()
        if (!PLAYLIST_ID_PATTERN.matches(playlistId)) {
            throw InvalidArgumentException(field = field)
        }
        return playlistId
    }

    private fun requireDistinct(
        sourceId: String,
        inSoundeoId: String,
        notInSoundeoId: String,
    ) {
        if (inSoundeoId == sourceId || inSoundeoId == notInSoundeoId) {
            throw InvalidArgumentException(field = FIELD_IN_SOUNDEO)
        }
        if (notInSoundeoId == sourceId) {
            throw InvalidArgumentException(field = FIELD_NOT_IN_SOUNDEO)
        }
    }

    private fun resolveStored(playlistId: String): SoundeoPlaylistView = try {
        userInfoGateway.findPlaylist(playlistId).toView()
    } catch (expected: ResourceNotFoundException) {
        SoundeoPlaylistView(id = playlistId, name = null, trackCount = null)
    } catch (expected: UpstreamErrorException) {
        SoundeoPlaylistView(id = playlistId, name = null, trackCount = null)
    } catch (expected: UpstreamInvalidPayloadException) {
        SoundeoPlaylistView(id = playlistId, name = null, trackCount = null)
    }

    private fun resolveForSave(playlistId: String, field: String): PlaylistRef = try {
        userInfoGateway.findPlaylist(playlistId)
    } catch (expected: ResourceNotFoundException) {
        throw InvalidArgumentException(expected, field = field)
    }

    companion object {
        const val FIELD_SOURCE = "sourcePlaylistId"
        const val FIELD_IN_SOUNDEO = "inSoundeoPlaylistId"
        const val FIELD_NOT_IN_SOUNDEO = "notInSoundeoPlaylistId"
        private val PLAYLIST_ID_PATTERN = Regex("^[A-Za-z0-9]{22}$")
    }
}

private fun PlaylistRef.toView() = SoundeoPlaylistView(
    id = id,
    name = name,
    trackCount = trackCount,
)
