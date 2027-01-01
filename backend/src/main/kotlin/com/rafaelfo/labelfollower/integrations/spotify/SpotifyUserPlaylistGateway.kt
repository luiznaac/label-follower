package com.rafaelfo.labelfollower.integrations.spotify

import com.rafaelfo.labelfollower.integrations.httputils.parsedBody
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.usecases.UserInfoGateway
import org.springframework.stereotype.Component
import java.time.Clock

@Component
class SpotifyUserPlaylistGateway(
    private val spotifyConfig: SpotifyConfig,
    private val spotifyUserAuth: SpotifyUserAuth,
    private val spotifyHttpClient: SpotifyHttpClient,
    private val clock: Clock,
) : UserInfoGateway {

    override fun createPlaylistWith(label: Label, tracks: Set<Track>) {
        val playlistId = spotifyUserAuth.withFreshAccessToken { userToken ->
            spotifyHttpClient.post(
                url = "${spotifyConfig.apiUri}/v1/me/playlists",
                headers = mapOf("Authorization" to "Bearer $userToken"),
                body = mapOf(
                    "name" to "${clock.instant()}-${label.name}",
                ),
            )
        }.parsedBody<SpotifyCreatePlaylistResponse>().id.requiredPayloadField()

        tracks.chunked(size = PLAYLIST_URIS_MAX)
            .forEach { chunkedTracks ->
                spotifyUserAuth.withFreshAccessToken { userToken ->
                    spotifyHttpClient.post(
                        url = "${spotifyConfig.apiUri}/v1/playlists/$playlistId/items",
                        headers = mapOf("Authorization" to "Bearer $userToken"),
                        body = mapOf(
                            "uris" to chunkedTracks.map { "spotify:track:${it.spotifyId}" },
                        ),
                    )
                }
            }
    }
}

private data class SpotifyCreatePlaylistResponse(val id: String? = null)
