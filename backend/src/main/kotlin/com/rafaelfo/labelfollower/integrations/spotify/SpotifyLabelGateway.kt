package com.rafaelfo.labelfollower.integrations.spotify

import com.rafaelfo.labelfollower.integrations.httputils.parsedBody
import com.rafaelfo.labelfollower.integrations.spotify.models.SpotifyAlbum
import com.rafaelfo.labelfollower.integrations.spotify.responses.SearchResponse
import com.rafaelfo.labelfollower.models.Label
import org.springframework.stereotype.Component

@Component
class SpotifyLabelGateway(
    private val spotifyAuth: SpotifyAuth,
    private val spotifyConfig: SpotifyConfig,
    private val spotifyHttpClient: SpotifyHttpClient,
) {

    fun findAlbumsBy(label: Label): Set<SpotifyAlbum> =
        searchTerms(label)
            .flatMap { term ->
                fetchPaged(SEARCH_MAX_LIMIT, SEARCH_MAX_DEPTH) { offset -> searchPage(term, offset) }
            }
            .distinctBy { it.id }
            .toSet()

    private fun searchTerms(label: Label): List<String> =
        (listOf(label.displayName) + label.aliases.sorted())
            .filter { it.isNotBlank() }
            .distinct()

    private fun searchPage(term: String, offset: Int): Pair<List<SpotifyAlbum>, Int> {
        val response = spotifyAuth.withToken { token ->
            spotifyHttpClient.get(
                url = spotifyConfig.apiUri,
                path = "v1/search",
                headers = mapOf("Authorization" to "Bearer $token"),
                queryParameters = spotifySearchQuery(
                    query = "label:\"$term\"",
                    type = SpotifySearchType.ALBUM,
                    offset = offset,
                ),
            )
        }.parsedBody<SearchResponse>()

        val albums = response.albums
        return albums?.items.nonNullElements().orEmpty() to (albums?.total ?: 0)
    }
}
