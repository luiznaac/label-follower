package com.rafaelfo.labelfollower.models

import java.time.LocalDateTime

enum class PlaylistRunStatus { OPEN, COMPLETE, FAILED }

data class PlaylistRun(
    val id: Int,
    val playlistId: String,
    val status: PlaylistRunStatus,
    val claimedAt: LocalDateTime?,
)

data class PlaylistRunTrack(
    val track: Track,
    val added: Boolean,
)
