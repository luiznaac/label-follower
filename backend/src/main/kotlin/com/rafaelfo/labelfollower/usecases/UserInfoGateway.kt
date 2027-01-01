package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.PlaylistRef
import com.rafaelfo.labelfollower.models.Track

interface UserInfoGateway {

    fun createPlaylist(label: Label): String

    fun addTracks(playlistId: String, tracks: Set<Track>)

    fun readPlaylistTrackIds(playlistId: String): Set<String>

    fun findPlaylist(playlistId: String): PlaylistRef
}
