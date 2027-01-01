package com.rafaelfo.labelfollower.integrations.spotify

import com.rafaelfo.labelfollower.integrations.httputils.parsedBody
import com.rafaelfo.labelfollower.integrations.spotify.models.SpotifyAlbum
import com.rafaelfo.labelfollower.integrations.spotify.models.SpotifyTrack
import org.springframework.stereotype.Component

@Component
class SpotifyAlbumGateway(
    private val spotifyAuth: SpotifyAuth,
    private val spotifyConfig: SpotifyConfig,
    private val spotifyHttpClient: SpotifyHttpClient,
) {

    fun findAlbumBy(track: SpotifyTrack): SpotifyAlbum {
        return spotifyAuth.withToken { token ->
            spotifyHttpClient.get(
                url = spotifyConfig.apiUri,
                path = "v1/albums/${track.requireAlbumId()}",
                headers = mapOf("Authorization" to "Bearer $token"),
            )
        }.parsedBody<SpotifyAlbum>().requireIdReleaseDateAndTracks()
    }

    fun findAlbumsById(albumIds: Set<String>): Set<SpotifyAlbum> = albumIds.chunked(ALBUM_IDS_MAX)
        .flatMap { fetchAlbumsById(it.toSet()) }
        .toSet()

    private fun fetchAlbumsById(albumIds: Set<String>): Set<SpotifyAlbum> {
        return spotifyAuth.withToken { token ->
            spotifyHttpClient.get(
                url = spotifyConfig.apiUri,
                path = "v1/albums",
                headers = mapOf("Authorization" to "Bearer $token"),
                queryParameters = mapOf("ids" to albumIds.joinToString(separator = ","))
            )
        }.parsedBody<AlbumsResponse>()
            .albums
            .nonNullElements()
            .map { it.requireIdReleaseDateAndTracks() }
            .toSet()
    }
}

private data class AlbumsResponse(
    val albums: List<SpotifyAlbum?>? = null,
)
