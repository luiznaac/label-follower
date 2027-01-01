package com.rafaelfo.labelfollower.api

import com.rafaelfo.labelfollower.usecases.SoundeoChecker
import com.rafaelfo.labelfollower.usecases.SoundeoConfigCommand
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
    fun config(): SoundeoConfigResponse = soundeoChecker.getConfig().toResponse()

    @GetMapping("/playlist/{playlistId}")
    fun lookup(@PathVariable playlistId: String): SoundeoPlaylistLookupResponse =
        soundeoChecker.lookupPlaylist(playlistId).toLookupResponse()

    @PutMapping("/config")
    fun save(@RequestBody request: SoundeoConfigRequest): SoundeoConfigResponse =
        soundeoChecker.saveConfig(
            SoundeoConfigCommand(
                sourcePlaylistId = request.sourcePlaylistId,
                inSoundeoPlaylistId = request.inSoundeoPlaylistId,
                notInSoundeoPlaylistId = request.notInSoundeoPlaylistId,
            ),
        ).toResponse()
}
