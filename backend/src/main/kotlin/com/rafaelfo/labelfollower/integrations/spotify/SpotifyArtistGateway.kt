package com.rafaelfo.labelfollower.integrations.spotify

import com.rafaelfo.labelfollower.integrations.httputils.parsedBody
import com.rafaelfo.labelfollower.integrations.spotify.models.SpotifyAlbum
import org.springframework.stereotype.Component

@Component
class SpotifyArtistGateway(
    private val spotifyAuth: SpotifyAuth,
    private val spotifyConfig: SpotifyConfig,
    private val spotifyHttpClient: SpotifyHttpClient,
) {

    fun findAlbumsByArtist(artistId: String): Set<SpotifyAlbum> =
        fetchPaged(ARTIST_ALBUMS_LIMIT) { offset -> albumsPage(artistId, offset) }

    private fun albumsPage(artistId: String, offset: Int): Pair<List<SpotifyAlbum>, Int> {
        val response = spotifyAuth.withToken { token ->
            spotifyHttpClient.get(
                url = spotifyConfig.apiUri,
                path = "v1/artists/$artistId/albums",
                headers = mapOf("Authorization" to "Bearer $token"),
                queryParameters = artistAlbumsQuery(offset),
            )
        }.parsedBody<ArtistAlbumsResponse>()

        return response.items.nonNullElements() to (response.total ?: 0)
    }
}

internal fun artistAlbumsQuery(offset: Int): Map<String, String> {
    require(offset >= 0) { "Get Artist's Albums offset must be non-negative" }
    return mapOf(
        "include_groups" to ARTIST_ALBUM_GROUPS,
        "limit" to ARTIST_ALBUMS_LIMIT.toString(),
        "offset" to offset.toString(),
    )
}

private const val ARTIST_ALBUMS_LIMIT = 50
private const val ARTIST_ALBUM_GROUPS = "album,single,compilation"

private data class ArtistAlbumsResponse(
    val items: List<SpotifyAlbum?>? = null,
    val total: Int? = null,
)
