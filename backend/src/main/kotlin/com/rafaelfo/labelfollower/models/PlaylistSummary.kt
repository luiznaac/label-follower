package com.rafaelfo.labelfollower.models

data class PlaylistSummary(
    val id: String,
    val name: String,
    val trackCount: Int,
)

fun PlaylistSummary.toRef() = SoundeoPlaylistRef(id = id, name = name, trackCount = trackCount)
