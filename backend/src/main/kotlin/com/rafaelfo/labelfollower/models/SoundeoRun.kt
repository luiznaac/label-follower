package com.rafaelfo.labelfollower.models

import java.time.LocalDateTime

enum class SoundeoRunStatus(val wireValue: String) {
    OPEN("open"),
    COMPLETE("complete"),
    FAILED("failed"),
    ;

    companion object {
        fun fromWire(value: String): SoundeoRunStatus =
            entries.firstOrNull { it.wireValue == value } ?: error("Unknown Soundeo run status: $value")
    }
}

enum class SoundeoOutcome(val wireValue: String) {
    IN_SOUNDEO("in_soundeo"),
    NOT_IN_SOUNDEO("not_in_soundeo"),
    UNRESOLVED("unresolved"),
    ;

    companion object {
        fun fromWire(value: String): SoundeoOutcome =
            entries.firstOrNull { it.wireValue == value } ?: error("Unknown Soundeo outcome: $value")
    }
}

data class SoundeoRun(
    val id: Int,
    val status: SoundeoRunStatus,
    val claimedAt: LocalDateTime?,
)

data class SoundeoTrackOutcome(
    val spotifyId: String,
    val name: String,
    val artists: List<String>,
    val outcome: SoundeoOutcome,
    val soundeoUrl: String?,
    val reason: String?,
    val addedToDestination: Boolean = false,
    val removedFromSource: Boolean = false,
)

data class SoundeoRunCounts(
    val inSoundeo: Int,
    val notInSoundeo: Int,
    val unresolved: Int,
)

data class SoundeoRunResult(
    val id: Int,
    val status: SoundeoRunStatus,
    val counts: SoundeoRunCounts,
    val outcomes: List<SoundeoTrackOutcome>,
) {
    companion object {
        fun of(run: SoundeoRun, outcomes: List<SoundeoTrackOutcome>): SoundeoRunResult =
            SoundeoRunResult(
                id = run.id,
                status = run.status,
                counts = SoundeoRunCounts(
                    inSoundeo = outcomes.count { it.outcome == SoundeoOutcome.IN_SOUNDEO },
                    notInSoundeo = outcomes.count { it.outcome == SoundeoOutcome.NOT_IN_SOUNDEO },
                    unresolved = outcomes.count { it.outcome == SoundeoOutcome.UNRESOLVED },
                ),
                outcomes = outcomes,
            )
    }
}

data class SoundeoRunSnapshot(
    val run: SoundeoRun,
    val outcomes: List<SoundeoTrackOutcome>,
)
