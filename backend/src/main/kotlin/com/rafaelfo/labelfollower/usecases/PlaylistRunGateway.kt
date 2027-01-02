package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.PlaylistRun
import com.rafaelfo.labelfollower.models.PlaylistRunTrack
import com.rafaelfo.labelfollower.models.Track

interface PlaylistRunGateway {

    fun findOpenRun(label: Label): PlaylistRun?

    fun isClaimLive(run: PlaylistRun): Boolean

    fun claim(runId: Int): Boolean

    fun releaseClaim(runId: Int)

    fun createRun(label: Label, spotifyPlaylistId: String): PlaylistRun

    fun appendTracks(runId: Int, tracks: Set<Track>)

    fun recordTrackProgress(runId: Int, isrc: String, added: Boolean)

    fun markRunComplete(runId: Int)

    fun markRunFailed(runId: Int)

    fun getRunTracks(runId: Int): List<PlaylistRunTrack>

    fun deliveredIsrcs(label: Label): Set<String>
}
