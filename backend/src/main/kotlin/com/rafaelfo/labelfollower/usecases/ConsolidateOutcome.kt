package com.rafaelfo.labelfollower.usecases

enum class ConsolidateStatus(val wireValue: String) {
    SUCCEEDED("succeeded"),
    NO_NEW_TRACKS("no_new_tracks"),
    FAILED("failed"),
}

enum class ConsolidateStage(val wireValue: String) {
    DISCOVERY("discovery"),
    PLAYLIST_CREATE("playlist_create"),
    PLAYLIST_READ("playlist_read"),
    PLAYLIST_ADD("playlist_add"),
    RECORD("record"),
}

data class ConsolidateOutcomeError(
    val code: String,
    val detail: String,
)

data class ConsolidateOutcome(
    val label: String,
    val status: ConsolidateStatus,
    val newTrackCount: Int,
    val playlistId: String?,
    val failedStage: ConsolidateStage?,
    val error: ConsolidateOutcomeError?,
)
