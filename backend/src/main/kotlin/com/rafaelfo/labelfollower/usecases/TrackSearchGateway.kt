package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.TrackSearchRow

enum class TrackSearchFailure(val wireValue: String) {
    TRANSPORT_FAILURE("transport_failure"),
    UNPARSEABLE_PAGE("unparseable_page"),
    UPSTREAM_STATUS("upstream_status"),
    SESSION_LOST("session_lost"),
}

sealed interface TrackSearchResult {
    data class Found(val rows: List<TrackSearchRow>) : TrackSearchResult
    data class Failed(val failure: TrackSearchFailure) : TrackSearchResult
}

interface TrackSearchGateway {
    fun search(baseTitle: String, artist: String): TrackSearchResult

    fun ensureAvailable() {}
}
