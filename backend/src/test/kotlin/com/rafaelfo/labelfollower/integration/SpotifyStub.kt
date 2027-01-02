package com.rafaelfo.labelfollower.integration

import com.rafaelfo.labelfollower.integrations.httputils.sharedJsonMapper
import okhttp3.HttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

data class StubTrack(val id: String, val name: String, val isrc: String)

data class StubPlaylistTrack(
    val id: String,
    val name: String = id,
    val artists: List<String> = listOf("Fixture Artist"),
)

data class StubPlaylist(
    val id: String,
    val name: String,
    val trackCount: Int,
    val tracks: List<StubPlaylistTrack> = emptyList(),
)

data class StubAlbum(
    val id: String,
    val name: String,
    val releaseDate: String,
    val tracks: List<StubTrack>,
    val albumType: String = "album",
)

data class StubRequest(
    val method: String,
    val path: String,
    val query: String?,
    val body: String,
)

enum class StubOperation { TRACK_LOOKUP, PLAYLIST_CREATE, PLAYLIST_ADD, PLAYLIST_REMOVE, PLAYLIST_READ }

sealed interface StubFault {
    val operation: StubOperation
    val label: String?
}

data class ErrorFault(
    override val operation: StubOperation,
    override val label: String? = null,
    val status: Int = 500,
) : StubFault

data class HoldFault(
    override val operation: StubOperation,
    override val label: String? = null,
    val arrived: CountDownLatch? = null,
    val release: CountDownLatch? = null,
) : StubFault

private const val TOKEN_PATH = "/api/token"
private const val HOLD_TIMEOUT_SECONDS = 10L
private const val DEFAULT_GRANTED_SCOPES =
    "playlist-modify-public playlist-modify-private " +
        "playlist-read-private playlist-read-collaborative"
private val LABEL_QUERY = Regex("""label:\s*"?([^"]+)"?""")
private val ISRC_QUERY = Regex("""isrc:\s*(\S+)""", RegexOption.IGNORE_CASE)
private val PLAYLIST_ITEMS_PATH = Regex("^/v1/playlists/([^/]+)/items$")
private val PLAYLIST_PATH = Regex("^/v1/playlists/([^/]+)$")
private val ARTIST_ALBUMS_PATH = Regex("^/v1/artists/[^/]+/albums$")

class SpotifyStub {

    private val lock = Any()
    private var catalog: Map<String, List<StubAlbum>> = emptyMap()
    private var playlistMetadata: Map<String, StubPlaylist> = emptyMap()
    private var forbiddenPlaylists: Set<String> = emptySet()
    private var grantedScopes: String = DEFAULT_GRANTED_SCOPES
    private var rejectRefreshToken: Boolean = false
    private val playlists = linkedMapOf<String, PlaylistFixture>()
    private val createdIds = mutableListOf<String>()
    private var playlistSequence = 0
    private val faults = mutableListOf<StubFault>()
    private val requestLog = mutableListOf<StubRequest>()

    fun reset(
        catalog: Map<String, List<StubAlbum>> = emptyMap(),
        playlists: Map<String, StubPlaylist> = emptyMap(),
        forbiddenPlaylists: Set<String> = emptySet(),
        grantedScopes: String = DEFAULT_GRANTED_SCOPES,
        rejectRefreshToken: Boolean = false,
    ) {
        synchronized(lock) {
            this.catalog = catalog
            this.playlistMetadata = playlists
            this.forbiddenPlaylists = forbiddenPlaylists
            this.grantedScopes = grantedScopes
            this.rejectRefreshToken = rejectRefreshToken
            this.playlists.clear()
            playlists.forEach { (id, playlist) ->
                this.playlists[id] = PlaylistFixture(
                    name = playlist.name,
                    label = playlist.name,
                    items = playlist.tracks.toMutableList(),
                )
            }
            createdIds.clear()
            playlistSequence = 0
            faults.clear()
            requestLog.clear()
        }
    }

    fun addFault(fault: StubFault) {
        synchronized(lock) { faults += fault }
    }

    fun requestCount(): Int = synchronized(lock) { requestLog.size }

    fun requests(): List<StubRequest> = synchronized(lock) { requestLog.toList() }

    fun createdPlaylistIds(): List<String> = synchronized(lock) { createdIds.toList() }

    fun playlistName(playlistId: String): String? = synchronized(lock) { playlists[playlistId]?.name }

    fun playlistUris(playlistId: String): List<String> =
        synchronized(lock) {
            playlists[playlistId]?.items?.map { "spotify:track:${it.id}" } ?: emptyList()
        }

    fun addAlbums(label: String, albums: List<StubAlbum>) {
        synchronized(lock) {
            catalog = catalog + (label to (catalog[label].orEmpty() + albums))
        }
    }

    fun deletePlaylist(playlistId: String) {
        synchronized(lock) { playlists.remove(playlistId) }
    }

    fun handle(request: RecordedRequest): MockResponse = synchronized(lock) {
        val url = checkNotNull(request.requestUrl)
        val method = request.method ?: ""
        val body = request.body.readUtf8()
        requestLog += StubRequest(
            method = method,
            path = url.encodedPath,
            query = url.encodedQuery,
            body = body,
        )
        route(method = method, url = url, body = body)
    }

    private fun route(method: String, url: HttpUrl, body: String): MockResponse {
        val path = url.encodedPath
        return when {
            method == "POST" && path == TOKEN_PATH -> tokenResponse(body)
            method == "GET" && path == "/v1/me" -> json(200, mapOf("id" to "spotify-user-1"))
            method == "GET" && path == "/v1/search" -> searchResponse(url)
            method == "GET" && path == "/v1/albums" -> albumsById(url)
            method == "GET" && path.startsWith("/v1/albums/") -> albumById(path.removePrefix("/v1/albums/"))
            method == "GET" && path == "/v1/tracks" -> tracksById(url)
            method == "GET" && path.startsWith("/v1/tracks/") -> trackById(path.removePrefix("/v1/tracks/"))
            method == "GET" && ARTIST_ALBUMS_PATH.matches(path) ->
                json(200, mapOf("items" to emptyList<Any>(), "total" to 0))
            method == "POST" && path == "/v1/me/playlists" -> createPlaylist(body)
            method == "POST" && PLAYLIST_ITEMS_PATH.matches(path) ->
                addItems(playlistIdFrom(path), body)
            method == "DELETE" && PLAYLIST_ITEMS_PATH.matches(path) ->
                removeItems(playlistIdFrom(path), body)
            method == "GET" && PLAYLIST_ITEMS_PATH.matches(path) -> readItems(playlistIdFrom(path))
            method == "GET" && PLAYLIST_PATH.matches(path) -> playlistMetadata(path.removePrefix("/v1/playlists/"))
            else -> errorResponse(404, "Not found")
        }
    }

    private fun tokenResponse(body: String): MockResponse = when (formValue(body, "grant_type")) {
        "authorization_code" -> json(
            200,
            mapOf(
                "access_token" to "stub-user-token",
                "token_type" to "Bearer",
                "scope" to grantedScopes,
                "expires_in" to "3600",
                "refresh_token" to "stub-refresh-token",
            ),
        )
        "refresh_token" -> if (rejectRefreshToken) {
            json(400, mapOf("error" to "invalid_grant", "error_description" to "Refresh token revoked"))
        } else {
            json(
                200,
                mapOf(
                    "access_token" to "stub-refreshed-token",
                    "token_type" to "Bearer",
                    "scope" to grantedScopes,
                    "expires_in" to "3600",
                ),
            )
        }
        else -> json(
            200,
            mapOf(
                "access_token" to "stub-client-token",
                "token_type" to "Bearer",
                "expires_in" to "3600",
            ),
        )
    }

    private fun searchResponse(url: HttpUrl): MockResponse = when (url.queryParameter("type")) {
        "album" -> albumSearch(url)
        "track" -> trackSearch(url)
        else -> searchPage(url, albums = emptyList(), tracks = emptyList())
    }

    private fun albumSearch(url: HttpUrl): MockResponse {
        val query = url.queryParameter("q").orEmpty()
        val labelName = LABEL_QUERY.find(query)?.groupValues?.get(1)?.trim()
        val albums = catalog.entries
            .firstOrNull { (name, _) -> name.equals(labelName, ignoreCase = true) }
            ?.value
            .orEmpty()
        return searchPage(url, albums = albums.map(::simplifiedAlbum), tracks = emptyList())
    }

    private fun trackSearch(url: HttpUrl): MockResponse {
        val query = url.queryParameter("q").orEmpty()
        val isrc = ISRC_QUERY.find(query)?.groupValues?.get(1)?.trim()
        return faulted(StubOperation.TRACK_LOOKUP, null) {
            val tracks = isrc?.let(::findTrackByIsrc)?.let { listOf(trackJson(it)) }.orEmpty()
            searchPage(url, albums = emptyList(), tracks = tracks)
        }
    }

    private fun searchPage(
        url: HttpUrl,
        albums: List<JsonObject>,
        tracks: List<JsonObject>,
    ): MockResponse {
        val limit = url.queryParameter("limit")?.toIntOrNull() ?: 10
        val offset = url.queryParameter("offset")?.toIntOrNull() ?: 0
        return json(
            200,
            mapOf(
                "albums" to page(albums, limit = limit, offset = offset),
                "tracks" to page(tracks, limit = limit, offset = offset),
            ),
        )
    }

    private fun albumsById(url: HttpUrl): MockResponse {
        val ids = url.queryParameter("ids").orEmpty().split(",").filter { it.isNotBlank() }
        val albums = ids.map { id -> findAlbum(id)?.let { fullAlbum(it) } }
        return json(200, mapOf("albums" to albums))
    }

    private fun albumById(id: String): MockResponse =
        findAlbum(id)?.let { json(200, fullAlbum(it)) } ?: errorResponse(404, "Album not found: $id")

    private fun tracksById(url: HttpUrl): MockResponse {
        val ids = url.queryParameter("ids").orEmpty().split(",").filter { it.isNotBlank() }
        val tracks = ids.map { id -> findTrack(id)?.let { trackJson(it) } }
        return json(200, mapOf("tracks" to tracks))
    }

    private fun trackById(id: String): MockResponse {
        val located = findTrack(id) ?: return errorResponse(404, "Track not found: $id")
        return faulted(StubOperation.TRACK_LOOKUP, null) {
            json(200, trackJson(located))
        }
    }

    private fun createPlaylist(body: String): MockResponse {
        val name = runCatching { sharedJsonMapper.readTree(body)["name"].asString() }.getOrNull()
        val label = catalog.keys.firstOrNull { key -> name.equals(key, ignoreCase = true) }
        return faulted(StubOperation.PLAYLIST_CREATE, label) {
            val id = "playlist-${++playlistSequence}"
            createdIds += id
            playlists[id] = PlaylistFixture(
                name = name.orEmpty(),
                label = label.orEmpty(),
                items = mutableListOf(),
            )
            json(200, mapOf("id" to id))
        }
    }

    private fun addItems(playlistId: String, body: String): MockResponse {
        val playlist = playlists[playlistId] ?: return errorResponse(404, "Playlist not found")
        val uris = runCatching {
            sharedJsonMapper.readTree(body)["uris"].values().map { it.asString() }
        }.getOrDefault(emptyList())
        return faulted(StubOperation.PLAYLIST_ADD, playlist.label) {
            uris.forEach { uri ->
                playlist.items += StubPlaylistTrack(uri.removePrefix("spotify:track:"))
            }
            json(201, mapOf("snapshot_id" to "stub-snapshot"))
        }
    }

    private fun removeItems(playlistId: String, body: String): MockResponse {
        val playlist = playlists[playlistId] ?: return errorResponse(404, "Playlist not found")
        val ids = runCatching {
            sharedJsonMapper.readTree(body)["items"].values().map { item ->
                item["uri"].asString().removePrefix("spotify:track:")
            }
        }.getOrDefault(emptyList())
        return faulted(StubOperation.PLAYLIST_REMOVE, playlist.label) {
            playlist.items.removeAll { it.id in ids }
            json(200, mapOf("snapshot_id" to "stub-snapshot"))
        }
    }

    private fun playlistMetadata(playlistId: String): MockResponse {
        if (playlistId in forbiddenPlaylists) {
            return errorResponse(403, "Insufficient client scope")
        }
        return playlistMetadata[playlistId]?.let { playlist ->
            json(
                200,
                mapOf(
                    "id" to playlist.id,
                    "name" to playlist.name,
                    "tracks" to mapOf("total" to playlist.trackCount),
                ),
            )
        } ?: errorResponse(404, "Playlist not found: $playlistId")
    }

    private fun readItems(playlistId: String): MockResponse {
        val playlist = playlists[playlistId] ?: return errorResponse(404, "Playlist not found")
        return faulted(StubOperation.PLAYLIST_READ, playlist.label) {
            val items = playlist.items.map { track ->
                mapOf(
                    "added_at" to "1970-01-01T00:00:00Z",
                    "track" to mapOf(
                        "id" to track.id,
                        "name" to track.name,
                        "artists" to track.artists.map { mapOf("name" to it) },
                    ),
                )
            }
            json(200, page(items, limit = items.size, offset = 0))
        }
    }

    private fun faulted(
        operation: StubOperation,
        label: String?,
        success: () -> MockResponse,
    ): MockResponse {
        val fault = consumeFault(operation, label) ?: return success()
        return if (fault is ErrorFault) {
            errorResponse(fault.status, "Fixture failure")
        } else {
            val hold = fault as HoldFault
            hold.arrived?.countDown()
            awaitRelease(hold)
            success()
        }
    }

    private fun consumeFault(operation: StubOperation, label: String?): StubFault? {
        val index = faults.indexOfFirst { fault ->
            fault.operation == operation &&
                (fault.label == null || fault.label.equals(label, ignoreCase = true))
        }
        return if (index == -1) null else faults.removeAt(index)
    }

    private fun awaitRelease(fault: HoldFault) {
        val release = fault.release ?: return
        check(release.await(HOLD_TIMEOUT_SECONDS, TimeUnit.SECONDS)) { "HoldFault was not released" }
    }

    private fun findAlbum(id: String): LocatedAlbum? = catalog.entries
        .flatMap { (label, albums) -> albums.map { album -> LocatedAlbum(label, album) } }
        .firstOrNull { it.album.id == id }

    private fun findTrack(id: String): LocatedTrack? = allTracks()
        .firstOrNull { it.track.id == id }

    private fun findTrackByIsrc(isrc: String): LocatedTrack? = allTracks()
        .firstOrNull { it.track.isrc.equals(isrc, ignoreCase = true) }

    private fun allTracks(): List<LocatedTrack> = catalog.entries
        .flatMap { (label, albums) ->
            albums.flatMap { album ->
                album.tracks.map { track -> LocatedTrack(label, album, track) }
            }
        }
}

private typealias JsonObject = Map<String, Any?>

private data class PlaylistFixture(
    val name: String,
    val label: String,
    val items: MutableList<StubPlaylistTrack>,
)

private data class LocatedAlbum(val label: String, val album: StubAlbum)
private data class LocatedTrack(val label: String, val album: StubAlbum, val track: StubTrack)

private fun playlistIdFrom(path: String): String = checkNotNull(PLAYLIST_ITEMS_PATH.matchEntire(path)) {
    "Not a playlist items path: $path"
}.groupValues[1]

private fun page(items: List<JsonObject>, limit: Int, offset: Int): JsonObject = mapOf(
    "items" to items.drop(offset).take(limit),
    "limit" to limit,
    "offset" to offset,
    "total" to items.size,
)

private fun simpleAlbumFields(album: StubAlbum): JsonObject = mapOf(
    "id" to album.id,
    "name" to album.name,
    "album_type" to album.albumType,
    "release_date" to album.releaseDate,
    "release_date_precision" to releaseDatePrecision(album.releaseDate),
)

private fun simplifiedAlbum(album: StubAlbum): JsonObject = simpleAlbumFields(album) +
    mapOf("total_tracks" to album.tracks.size)

private fun fullAlbum(located: LocatedAlbum): JsonObject = simpleAlbumFields(located.album) + mapOf(
    "label" to located.label,
    "copyrights" to listOf(
        mapOf("text" to "${located.album.releaseDate.take(4)} ${located.label}", "type" to "P"),
    ),
    "artists" to listOf(mapOf("id" to "artist-fixture", "name" to "Fixture Artist")),
    "tracks" to mapOf(
        "items" to located.album.tracks.map { trackJson(LocatedTrack(located.label, located.album, it)) },
        "total" to located.album.tracks.size,
    ),
)

private fun trackJson(located: LocatedTrack): Map<String, Any?> = mapOf(
    "id" to located.track.id,
    "name" to located.track.name,
    "artists" to listOf(mapOf("id" to "artist-fixture", "name" to "Fixture Artist")),
    "album" to simplifiedAlbum(located.album),
    "external_ids" to mapOf("isrc" to located.track.isrc),
)

private fun releaseDatePrecision(releaseDate: String): String = when (releaseDate.length) {
    4 -> "year"
    7 -> "month"
    else -> "day"
}

private fun formValue(body: String, key: String): String? = body.split("&").firstNotNullOfOrNull { part ->
    val separator = part.indexOf('=')
    if (separator == -1) return@firstNotNullOfOrNull null
    val name = URLDecoder.decode(part.substring(0, separator), StandardCharsets.UTF_8)
    if (name == key) {
        URLDecoder.decode(part.substring(separator + 1), StandardCharsets.UTF_8)
    } else {
        null
    }
}

private fun json(status: Int, payload: Any?): MockResponse =
    MockResponse().setResponseCode(status).setHeader("Content-Type", "application/json").setBody(payload.toJsonBody())

private fun errorResponse(status: Int, message: String): MockResponse =
    json(status, mapOf("error" to mapOf("status" to status, "message" to message)))

private fun Any?.toJsonBody(): String = sharedJsonMapper.writeValueAsString(this)
