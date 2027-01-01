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

    fun findAlbumsBy(label: Label): Set<SpotifyAlbum> = getAlbums(0, label)

    private fun getAlbums(startingOffset: Int, label: Label): Set<SpotifyAlbum> {
        val response = spotifyAuth.withToken { token ->
            spotifyHttpClient.get(
                url = spotifyConfig.apiUri,
                path = "v1/search",
                headers = mapOf("Authorization" to "Bearer $token"),
                queryParameters = spotifySearchQuery(
                    query = "label:\"${label.displayName}\"",
                    type = SpotifySearchType.ALBUM,
                    offset = startingOffset,
                ),
            )
        }.parsedBody<SearchResponse>()

        val albums = response.albums
        val items = albums?.items.nonNullElements()
        val nextOffset = nextSearchOffset(startingOffset, albums?.total ?: 0)
        return if (nextOffset != null) {
            getAlbums(nextOffset, label) + items
        } else {
            items.toSet()
        }
    }
}
