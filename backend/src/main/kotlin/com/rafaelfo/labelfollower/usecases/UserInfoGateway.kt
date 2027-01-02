package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.PlaylistSummary
import com.rafaelfo.labelfollower.models.PlaylistTrack
import com.rafaelfo.labelfollower.models.Track

interface UserInfoGateway {

    fun createPlaylist(label: Label): String

    fun addTracks(playlistId: String, tracks: Set<Track>)

    fun readPlaylistTrackIds(playlistId: String): Set<String>

    fun getPlaylist(playlistId: String): PlaylistSummary

    fun getPlaylistTracks(playlistId: String): List<PlaylistTrack>

    fun addTrackIds(playlistId: String, spotifyTrackIds: List<String>)

    fun removeTrackIds(playlistId: String, spotifyTrackIds: List<String>)
}
