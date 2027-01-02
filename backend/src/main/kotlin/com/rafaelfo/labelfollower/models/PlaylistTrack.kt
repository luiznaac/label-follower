package com.rafaelfo.labelfollower.models

data class PlaylistTrack(
    val spotifyId: String,
    val name: String,
    val artists: List<String>,
)
