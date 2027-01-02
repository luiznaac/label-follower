package com.rafaelfo.labelfollower.integrations.spotify

import com.rafaelfo.labelfollower.integrations.httputils.parsedBody
import com.rafaelfo.labelfollower.integrations.spotify.models.SpotifyTrack
import com.rafaelfo.labelfollower.integrations.spotify.responses.SearchResponse
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import org.springframework.stereotype.Component

@Component
class SpotifyTrackGateway(
    private val spotifyAuth: SpotifyAuth,
    private val spotifyConfig: SpotifyConfig,
    private val spotifyHttpClient: SpotifyHttpClient,
) {

    fun findTrackBy(isrc: String): SpotifyTrack? {
        val response = spotifyAuth.withToken { token ->
            spotifyHttpClient.get(
                url = spotifyConfig.apiUri,
                path = "v1/search",
                headers = mapOf("Authorization" to "Bearer $token"),
                queryParameters = spotifySearchQuery(
                    query = "isrc:$isrc",
                    type = SpotifySearchType.TRACK,
                ),
            )
        }.parsedBody<SearchResponse>()

        return response.tracks?.items.nonNullElements().firstOrNull()
    }

    fun findTrackById(trackId: String): SpotifyTrack? = try {
        spotifyAuth.withToken { token ->
            spotifyHttpClient.get(
                url = spotifyConfig.apiUri,
                path = "v1/tracks/$trackId",
                headers = mapOf("Authorization" to "Bearer $token"),
                notFoundIsResourceNotFound = true,
            )
        }.parsedBody<SpotifyTrack>()
    } catch (expected: ResourceNotFoundException) {
        null
    }

    fun findTracksById(trackIds: Set<String>): Set<SpotifyTrack> = trackIds.chunked(TRACK_IDS_MAX)
        .flatMap { fetchTracksById(it.toSet()) }
        .toSet()

    private fun fetchTracksById(trackIds: Set<String>): Set<SpotifyTrack> {
        return spotifyAuth.withToken { token ->
            spotifyHttpClient.get(
                url = spotifyConfig.apiUri,
                path = "v1/tracks",
                headers = mapOf("Authorization" to "Bearer $token"),
                queryParameters = mapOf("ids" to trackIds.joinToString(separator = ","))
            )
        }.parsedBody<TracksResponse>()
            .tracks
            .nonNullElements()
            .toSet()
    }
}

private data class TracksResponse(
    val tracks: List<SpotifyTrack?>? = null,
)
