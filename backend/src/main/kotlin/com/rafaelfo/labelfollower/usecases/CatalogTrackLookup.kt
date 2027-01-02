package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.TrackSearchRow
import com.rafaelfo.labelfollower.models.TrackTitleMatching
import org.springframework.stereotype.Service

sealed interface CatalogLookupOutcome {
    data class Found(val url: String, val row: TrackSearchRow) : CatalogLookupOutcome
    data object Miss : CatalogLookupOutcome
    data class Unresolved(val failure: TrackSearchFailure) : CatalogLookupOutcome
}

@Service
class CatalogTrackLookup(
    private val searchGateway: TrackSearchGateway,
) {

    fun lookup(title: String, artists: List<String>): CatalogLookupOutcome =
        TrackTitleMatching.baseTitle(title)
            .takeIf(String::isNotEmpty)
            ?.let { baseTitle -> searchArtists(title, artists, baseTitle) }
            ?: CatalogLookupOutcome.Miss

    private fun searchArtists(title: String, artists: List<String>, baseTitle: String): CatalogLookupOutcome {
        var firstFailure: TrackSearchFailure? = null
        for (artist in artists) {
            when (val result = searchGateway.search(baseTitle, artist)) {
                is TrackSearchResult.Failed ->
                    if (firstFailure == null) firstFailure = result.failure
                is TrackSearchResult.Found -> {
                    val match = TrackTitleMatching.firstMatch(title, artists, result.rows)
                    if (match != null) return CatalogLookupOutcome.Found(match.url, match)
                }
            }
        }
        return firstFailure?.let(CatalogLookupOutcome::Unresolved) ?: CatalogLookupOutcome.Miss
    }
}
