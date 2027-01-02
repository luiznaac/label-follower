package com.rafaelfo.labelfollower.api

import com.rafaelfo.labelfollower.models.PlaylistSummary
import com.rafaelfo.labelfollower.models.SoundeoConfigView
import com.rafaelfo.labelfollower.models.SoundeoPlaylistRef
import com.rafaelfo.labelfollower.usecases.SoundeoChecker
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/soundeo")
class SoundeoController(
    private val soundeoChecker: SoundeoChecker,
) {

    @GetMapping("/config")
    fun config(): SoundeoConfigResponse = soundeoChecker.config().toResponse()

    @GetMapping("/playlist/{playlistId}")
    fun lookupPlaylist(@PathVariable playlistId: String): SoundeoPlaylistResponse =
        soundeoChecker.lookupPlaylist(playlistId).toResponse()

    @PutMapping("/config")
    fun saveConfig(@RequestBody request: SaveSoundeoConfigRequest): SoundeoConfigResponse =
        soundeoChecker.saveConfig(
            sourcePlaylistId = request.sourcePlaylistId,
            inSoundeoPlaylistId = request.inSoundeoPlaylistId,
            notInSoundeoPlaylistId = request.notInSoundeoPlaylistId,
        ).toResponse()
}

data class SoundeoConfigResponse(
    val configured: Boolean,
    val source: SoundeoPlaylistRefResponse?,
    val inSoundeo: SoundeoPlaylistRefResponse?,
    val notInSoundeo: SoundeoPlaylistRefResponse?,
)

data class SoundeoPlaylistRefResponse(
    val id: String,
    val name: String?,
    val trackCount: Int?,
)

data class SoundeoPlaylistResponse(
    val id: String,
    val name: String,
    val trackCount: Int,
)

data class SaveSoundeoConfigRequest(
    val sourcePlaylistId: String = "",
    val inSoundeoPlaylistId: String = "",
    val notInSoundeoPlaylistId: String = "",
)

internal fun SoundeoConfigView.toResponse() = SoundeoConfigResponse(
    configured = configured,
    source = source?.toResponse(),
    inSoundeo = inSoundeo?.toResponse(),
    notInSoundeo = notInSoundeo?.toResponse(),
)

internal fun SoundeoPlaylistRef.toResponse() = SoundeoPlaylistRefResponse(
    id = id,
    name = name,
    trackCount = trackCount,
)

internal fun PlaylistSummary.toResponse() = SoundeoPlaylistResponse(
    id = id,
    name = name,
    trackCount = trackCount,
)
