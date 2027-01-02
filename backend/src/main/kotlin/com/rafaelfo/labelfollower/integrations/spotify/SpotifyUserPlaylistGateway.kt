package com.rafaelfo.labelfollower.integrations.spotify

import com.rafaelfo.labelfollower.integrations.httputils.parsedBody
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.PlaylistSummary
import com.rafaelfo.labelfollower.models.PlaylistTrack
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.usecases.UserInfoGateway
import com.rafaelfo.labelfollower.usecases.error.PermissionDeniedException
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import com.rafaelfo.labelfollower.usecases.error.UpstreamInvalidPayloadException
import org.springframework.stereotype.Component
import java.time.Clock

@Component
class SpotifyUserPlaylistGateway(
    private val spotifyConfig: SpotifyConfig,
    private val spotifyUserAuth: SpotifyUserAuth,
    private val spotifyHttpClient: SpotifyHttpClient,
    private val clock: Clock,
) : UserInfoGateway {

    override fun createPlaylist(label: Label): String =
        spotifyUserAuth.withFreshAccessToken { userToken ->
            spotifyHttpClient.post(
                url = "${spotifyConfig.apiUri}/v1/me/playlists",
                headers = authHeaders(userToken),
                body = mapOf(
                    "name" to "${clock.instant()}-${label.displayName}",
                ),
            )
        }.parsedBody<SpotifyCreatePlaylistResponse>().id.requiredPayloadField()

    override fun addTracks(playlistId: String, tracks: Set<Track>) {
        addTrackIds(playlistId, tracks.map { it.spotifyId })
    }

    override fun addTrackIds(playlistId: String, spotifyTrackIds: List<String>) {
        spotifyTrackIds.chunked(size = PLAYLIST_URIS_MAX)
            .forEach { chunkedTrackIds ->
                spotifyUserAuth.withFreshAccessToken { userToken ->
                    spotifyHttpClient.post(
                        url = "${spotifyConfig.apiUri}/v1/playlists/$playlistId/items",
                        headers = authHeaders(userToken),
                        body = mapOf(
                            "uris" to chunkedTrackIds.map { "spotify:track:$it" },
                        ),
                    )
                }
            }
    }

    override fun removeTrackIds(playlistId: String, spotifyTrackIds: List<String>) {
        spotifyTrackIds.chunked(size = PLAYLIST_URIS_MAX)
            .forEach { chunkedTrackIds ->
                spotifyUserAuth.withFreshAccessToken { userToken ->
                    spotifyHttpClient.delete(
                        url = spotifyConfig.apiUri,
                        path = "v1/playlists/$playlistId/items",
                        headers = authHeaders(userToken),
                        body = mapOf(
                            "items" to chunkedTrackIds.map { mapOf("uri" to "spotify:track:$it") },
                        ),
                    )
                }
            }
    }

    override fun readPlaylistTrackIds(playlistId: String): Set<String> =
        readPlaylistItems(playlistId = playlistId)
            .mapNotNull { (it?.track ?: it?.item)?.id?.takeIf(String::isNotBlank) }
            .toSet()

    override fun getPlaylistTracks(playlistId: String): List<PlaylistTrack> =
        readPlaylistItems(playlistId = playlistId).mapNotNull(::toPlaylistTrack)

    private fun toPlaylistTrack(item: SpotifyPlaylistItem?): PlaylistTrack? {
        val track = item?.track ?: item?.item ?: return null
        val id = track.id?.takeIf(String::isNotBlank) ?: return null
        return PlaylistTrack(
            spotifyId = id,
            name = track.name?.takeIf(String::isNotBlank) ?: id,
            artists = track.artists.orEmpty()
                .mapNotNull { it?.name?.takeIf(String::isNotBlank) },
        )
    }

    override fun getPlaylist(playlistId: String): PlaylistSummary = try {
        spotifyUserAuth.withFreshAccessToken { userToken ->
            spotifyHttpClient.get(
                url = spotifyConfig.apiUri,
                path = "v1/playlists/$playlistId",
                headers = authHeaders(userToken),
                notFoundIsResourceNotFound = true,
            )
        }.parsedBody<SpotifyPlaylistResponse>().toSummary()
    } catch (expected: PermissionDeniedException) {
        throw ResourceNotFoundException(expected)
    }

    private fun readPlaylistItems(
        playlistId: String,
        offset: Int = 0,
        collected: List<SpotifyPlaylistItem?> = emptyList(),
    ): List<SpotifyPlaylistItem?> {
        val page = fetchPlaylistItemsPage(playlistId = playlistId, offset = offset)
        val rawItems = page.items.orEmpty()
        val items = collected + rawItems
        val nextOffset = offset + rawItems.size
        val total = page.total ?: return items
        return if (rawItems.isEmpty() || nextOffset >= total) {
            items
        } else {
            readPlaylistItems(
                playlistId = playlistId,
                offset = nextOffset,
                collected = items,
            )
        }
    }

    private fun fetchPlaylistItemsPage(
        playlistId: String,
        offset: Int,
    ): SpotifyPlaylistItemsResponse = spotifyUserAuth.withFreshAccessToken { userToken ->
        spotifyHttpClient.get(
            url = spotifyConfig.apiUri,
            path = "v1/playlists/$playlistId/items",
            headers = authHeaders(userToken),
            queryParameters = mapOf(
                "limit" to PLAYLIST_ITEMS_PAGE_SIZE.toString(),
                "offset" to offset.toString(),
            ),
            notFoundIsResourceNotFound = true,
        )
    }.parsedBody()

    private fun authHeaders(userToken: String) = mapOf("Authorization" to "Bearer $userToken")
}

private data class SpotifyCreatePlaylistResponse(val id: String? = null)

private data class SpotifyPlaylistItemsResponse(
    val items: List<SpotifyPlaylistItem?>? = null,
    val total: Int? = null,
)

private data class SpotifyPlaylistItem(
    val track: SpotifyPlaylistTrack? = null,
    val item: SpotifyPlaylistTrack? = null,
)

private data class SpotifyPlaylistTrack(
    val id: String? = null,
    val name: String? = null,
    val artists: List<SpotifyPlaylistArtist?>? = null,
)

private data class SpotifyPlaylistArtist(val name: String? = null)

private data class SpotifyPlaylistResponse(
    val id: String? = null,
    val name: String? = null,
    val tracks: SpotifyPlaylistTracks? = null,
)

private data class SpotifyPlaylistTracks(val total: Int? = null)

private fun SpotifyPlaylistResponse.toSummary() = PlaylistSummary(
    id = id.requiredPayloadField(),
    name = name.requiredPayloadField(),
    trackCount = tracks?.total ?: throw UpstreamInvalidPayloadException(),
)
