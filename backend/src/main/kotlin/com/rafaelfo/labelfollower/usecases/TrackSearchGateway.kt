package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.TrackSearchRow

enum class TrackSearchFailure {
    TRANSPORT_FAILURE,
    UNPARSEABLE_PAGE,
    UPSTREAM_STATUS,
    SESSION_LOST,
}

sealed interface TrackSearchResult {
    data class Found(val rows: List<TrackSearchRow>) : TrackSearchResult
    data class Failed(val failure: TrackSearchFailure) : TrackSearchResult
}

interface TrackSearchGateway {
    fun search(baseTitle: String, artist: String): TrackSearchResult
}
