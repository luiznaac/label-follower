package com.rafaelfo.labelfollower.api

import com.rafaelfo.labelfollower.usecases.ConsolidateOutcome

data class ConsolidateResponse(
    val outcomes: List<ConsolidateOutcomeResponse>,
)

data class ConsolidateOutcomeResponse(
    val label: String,
    val status: String,
    val newTrackCount: Int,
    val playlistId: String?,
    val failedStage: String?,
    val error: ConsolidateOutcomeErrorResponse?,
)

data class ConsolidateOutcomeErrorResponse(
    val code: String,
    val detail: String,
)

internal fun List<ConsolidateOutcome>.toResponse(): ConsolidateResponse =
    ConsolidateResponse(outcomes = map { it.toResponse() })

internal fun ConsolidateOutcome.toResponse(): ConsolidateOutcomeResponse = ConsolidateOutcomeResponse(
    label = label,
    status = status.wireValue,
    newTrackCount = newTrackCount,
    playlistId = playlistId,
    failedStage = failedStage?.wireValue,
    error = error?.let { ConsolidateOutcomeErrorResponse(code = it.code, detail = it.detail) },
)
