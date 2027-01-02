package com.rafaelfo.labelfollower.integrations.spotify

import com.rafaelfo.labelfollower.integrations.httputils.RafaHttp
import com.rafaelfo.labelfollower.integrations.httputils.sharedJsonMapper
import com.rafaelfo.labelfollower.integrations.httputils.toJson
import com.rafaelfo.labelfollower.integrations.spotify.models.SpotifyArtist
import com.rafaelfo.labelfollower.models.Album
import com.rafaelfo.labelfollower.models.CatalogInterval
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.ReleaseDate
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.models.TrackLookup
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import com.rafaelfo.labelfollower.usecases.error.UpstreamInvalidPayloadException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class SpotifyContractTest : StringSpec({

    val requestedLabel = Label.seed("Label 1")

    "maps a track payload missing its id to upstream_invalid_payload" {
        withHarness { harness ->
            harness.enqueueJson(searchTrackBody(trackPayload(id = null)))

            shouldThrow<UpstreamInvalidPayloadException> {
                harness.gateway.findTrackBy(ISRC)
            }
        }
    }

    "maps a track payload with a blank id or name to upstream_invalid_payload" {
        withHarness { harness ->
            harness.enqueueJson(searchTrackBody(trackPayload(id = " ")))

            shouldThrow<UpstreamInvalidPayloadException> {
                harness.gateway.findTrackBy(ISRC)
            }
        }
        withHarness { harness ->
            harness.enqueueJson(searchTrackBody(trackPayload(name = "")))

            shouldThrow<UpstreamInvalidPayloadException> {
                harness.gateway.findTrackBy(ISRC)
            }
        }
    }

    "infers nothing required from absent optional track artists" {
        withHarness { harness ->
            harness.enqueueJson(searchTrackBody(trackPayload(artists = null)))
            harness.enqueueJson(searchTrackBody(trackPayload(artists = null)))
            harness.enqueueJson(albumPayload().toJson())

            harness.trackGateway.findTrackBy(ISRC)?.artists.orEmpty() shouldBe emptySet<SpotifyArtist?>()
            harness.gateway.findTrackBy(ISRC) shouldBe TrackLookup(
                track = Track(name = "Track 1", isrc = ISRC, spotifyId = "track-1"),
                label = Label.seed(
                    reportedLabel = "Label 1",
                    copyrights = setOf("2023 Label 1"),
                    ownerKeys = setOf("label 1"),
                    artistIds = setOf("artist-1"),
                ),
            )
        }
    }

    "maps an album payload with a missing or blank label to upstream_invalid_payload" {
        withHarness { harness ->
            harness.enqueueJson(searchTrackBody(trackPayload()))
            harness.enqueueJson(albumPayload(label = null).toJson())

            shouldThrow<UpstreamInvalidPayloadException> {
                harness.gateway.findTrackBy(ISRC)
            }
        }
        withHarness { harness ->
            harness.enqueueJson(searchTrackBody(trackPayload()))
            harness.enqueueJson(albumPayload(label = "  ").toJson())

            shouldThrow<UpstreamInvalidPayloadException> {
                harness.gateway.findTrackBy(ISRC)
            }
        }
    }

    "treats absent album copyrights as an empty copyright set" {
        withHarness { harness ->
            harness.enqueueJson(searchTrackBody(trackPayload()))
            harness.enqueueJson(albumPayload(copyrights = null).toJson())

            harness.gateway.findTrackBy(ISRC)?.label shouldBe Label.seed(
                reportedLabel = "Label 1",
                artistIds = setOf("artist-1"),
            )
        }
    }

    "maps a track lookup whose track has no album to upstream_invalid_payload" {
        withHarness { harness ->
            harness.enqueueJson(searchTrackBody(trackPayload(albumId = null)))

            shouldThrow<UpstreamInvalidPayloadException> {
                harness.gateway.findTrackBy(ISRC)
            }
        }
    }

    "maps a full album missing its tracks items to upstream_invalid_payload" {
        withHarness { harness ->
            harness.enqueueJson(searchAlbumBody(listOf(searchAlbumPayload())))
            harness.enqueueJson(bulkAlbumsBody(albumPayload(tracks = null)))

            shouldThrow<UpstreamInvalidPayloadException> {
                harness.gateway.searchAlbums(requestedLabel, WIDE_INTERVAL)
            }
        }
    }

    "maps a full album with a missing or blank release date to upstream_invalid_payload" {
        withHarness { harness ->
            harness.enqueueJson(searchAlbumBody(listOf(searchAlbumPayload())))
            harness.enqueueJson(bulkAlbumsBody(albumPayload(releaseDate = null)))

            shouldThrow<UpstreamInvalidPayloadException> {
                harness.gateway.searchAlbums(requestedLabel, WIDE_INTERVAL)
            }
        }
        withHarness { harness ->
            harness.enqueueJson(searchAlbumBody(listOf(searchAlbumPayload())))
            harness.enqueueJson(bulkAlbumsBody(albumPayload(releaseDate = " ")))

            shouldThrow<UpstreamInvalidPayloadException> {
                harness.gateway.searchAlbums(requestedLabel, WIDE_INTERVAL)
            }
        }
    }

    "maps a full album with a missing or blank id to upstream_invalid_payload" {
        withHarness { harness ->
            harness.enqueueJson(searchAlbumBody(listOf(searchAlbumPayload())))
            harness.enqueueJson(bulkAlbumsBody(albumPayload(id = null)))

            shouldThrow<UpstreamInvalidPayloadException> {
                harness.gateway.searchAlbums(requestedLabel, WIDE_INTERVAL)
            }
        }
        withHarness { harness ->
            harness.enqueueJson(searchAlbumBody(listOf(searchAlbumPayload())))
            harness.enqueueJson(bulkAlbumsBody(albumPayload(id = " ")))

            shouldThrow<UpstreamInvalidPayloadException> {
                harness.gateway.searchAlbums(requestedLabel, WIDE_INTERVAL)
            }
        }
    }

    "maps a full album with a missing or blank album type to upstream_invalid_payload" {
        withHarness { harness ->
            harness.enqueueJson(searchAlbumBody(listOf(searchAlbumPayload())))
            harness.enqueueJson(bulkAlbumsBody(albumPayload(albumType = null)))

            shouldThrow<UpstreamInvalidPayloadException> {
                harness.gateway.searchAlbums(requestedLabel, WIDE_INTERVAL)
            }
        }
        withHarness { harness ->
            harness.enqueueJson(searchAlbumBody(listOf(searchAlbumPayload())))
            harness.enqueueJson(bulkAlbumsBody(albumPayload(albumType = " ")))

            shouldThrow<UpstreamInvalidPayloadException> {
                harness.gateway.searchAlbums(requestedLabel, WIDE_INTERVAL)
            }
        }
    }

    "creates a playlist through the me endpoint named with the label display name and returns its id" {
        withHarness { harness ->
            harness.enqueueJson("""{"id":"playlist-1"}""")

            harness.playlistGateway.createPlaylist(
                Label.seed("Label 1"),
            ) shouldBe "playlist-1"

            val request = harness.server.takeRequest()
            request.method shouldBe "POST"
            requestUrl(request).encodedPath shouldBe "/v1/me/playlists"
            request.body.readUtf8() shouldBe """{"name":"Label 1"}"""
        }
    }

    "adds tracks through the playlist items endpoint in chunks of up to 100" {
        withHarness { harness ->
            harness.enqueueJson("""{"snapshot_id":"snapshot-1"}""")
            harness.enqueueJson("""{"snapshot_id":"snapshot-2"}""")
            val tracks = (0 until 101).map { index ->
                Track(name = "Track $index", isrc = "ISRC$index", spotifyId = "track-$index")
            }.toSet()

            harness.playlistGateway.addTracks("playlist-1", tracks)

            val firstAdd = harness.server.takeRequest()
            val secondAdd = harness.server.takeRequest()
            firstAdd.method shouldBe "POST"
            secondAdd.method shouldBe "POST"
            requestUrl(firstAdd).encodedPath shouldBe "/v1/playlists/playlist-1/items"
            requestUrl(secondAdd).encodedPath shouldBe "/v1/playlists/playlist-1/items"
            val firstUris = addUris(firstAdd)
            val secondUris = addUris(secondAdd)
            firstUris.size shouldBe 100
            secondUris.size shouldBe 1
            (firstUris + secondUris).all { it.startsWith("spotify:track:") } shouldBe true
            harness.server.requestCount shouldBe 2
        }
    }

    "reads playlist track ids from the playlist items endpoint" {
        withHarness { harness ->
            harness.enqueueJson(
                playlistItemsBody(listOf("track-1", "track-2", null)),
            )

            harness.playlistGateway.readPlaylistTrackIds("playlist-1") shouldBe setOf(
                "track-1",
                "track-2",
            )

            val request = harness.server.takeRequest()
            request.method shouldBe "GET"
            requestUrl(request).encodedPath shouldBe "/v1/playlists/playlist-1/items"
        }
    }

    "reads every page of playlist items" {
        withHarness { harness ->
            harness.server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val offset = requestUrl(request).queryParameter("offset")?.toInt() ?: 0
                    return when (offset) {
                        0 -> MockResponse().setResponseCode(200)
                            .setBody(playlistItemsBody(listOf("track-1", "track-2"), total = 3, offset = 0))
                        2 -> MockResponse().setResponseCode(200)
                            .setBody(playlistItemsBody(listOf("track-3"), total = 3, offset = 2))
                        else -> MockResponse().setResponseCode(500)
                    }
                }
            }

            harness.playlistGateway.readPlaylistTrackIds("playlist-1") shouldBe setOf(
                "track-1",
                "track-2",
                "track-3",
            )

            val firstPage = harness.server.takeRequest()
            val secondPage = harness.server.takeRequest()
            requestUrl(firstPage).queryParameter("offset") shouldBe "0"
            requestUrl(secondPage).queryParameter("offset") shouldBe "2"
        }
    }

    "advances playlist pagination by the raw page size when items are absent" {
        withHarness { harness ->
            harness.server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val offset = requestUrl(request).queryParameter("offset")?.toInt() ?: 0
                    return when (offset) {
                        0 -> MockResponse().setResponseCode(200)
                            .setBody(playlistItemsBody(listOf("track-1", null), total = 3, offset = 0))
                        2 -> MockResponse().setResponseCode(200)
                            .setBody(playlistItemsBody(listOf("track-3"), total = 3, offset = 2))
                        else -> MockResponse().setResponseCode(500)
                    }
                }
            }

            harness.playlistGateway.readPlaylistTrackIds("playlist-1") shouldBe setOf(
                "track-1",
                "track-3",
            )

            val firstPage = harness.server.takeRequest()
            val secondPage = harness.server.takeRequest()
            requestUrl(firstPage).queryParameter("offset") shouldBe "0"
            requestUrl(secondPage).queryParameter("offset") shouldBe "2"
        }
    }

    "maps a missing playlist add to resource_not_found" {
        withHarness { harness ->
            harness.server.enqueue(
                MockResponse()
                    .setResponseCode(404)
                    .setBody("""{"error":{"status":404,"message":"Playlist not found"}}"""),
            )

            shouldThrow<ResourceNotFoundException> {
                harness.playlistGateway.addTracks(
                    "missing-playlist",
                    setOf(Track(name = "Track 1", isrc = ISRC, spotifyId = "track-1")),
                )
            }
        }
    }

    "maps a missing playlist read to resource_not_found" {
        withHarness { harness ->
            harness.server.enqueue(
                MockResponse()
                    .setResponseCode(404)
                    .setBody("""{"error":{"status":404,"message":"Playlist not found"}}"""),
            )

            shouldThrow<ResourceNotFoundException> {
                harness.playlistGateway.readPlaylistTrackIds("missing-playlist")
            }
        }
    }

    "maps a create-playlist payload missing or blank id to upstream_invalid_payload" {
        withHarness { harness ->
            harness.enqueueJson("{}")

            shouldThrow<UpstreamInvalidPayloadException> {
                harness.playlistGateway.createPlaylist(
                    Label.seed("Label 1"),
                )
            }
        }
        withHarness { harness ->
            harness.enqueueJson("""{"id":"  "}""")

            shouldThrow<UpstreamInvalidPayloadException> {
                harness.playlistGateway.createPlaylist(
                    Label.seed("Label 1"),
                )
            }
        }
    }

    "search album requests keep limit within 1..10 and paginate by that limit" {
        withHarness { harness ->
            val total = 25
            (0..20 step 10).forEach { offset ->
                harness.enqueueJson(searchAlbumPage(offset = offset, limit = 10, total = total))
            }

            harness.labelGateway.findAlbumsBy(requestedLabel).size shouldBe total

            val requests = List(3) { harness.server.takeRequest() }
            val offsets = requests.map { request ->
                requestUrl(request).encodedPath shouldBe "/v1/search"
                requestUrl(request).queryParameter("type") shouldBe "album"
                val limit = queryInt(request, "limit")
                val offset = queryInt(request, "offset")
                (limit in 1..10) shouldBe true
                (offset + limit <= 1000) shouldBe true
                offset
            }
            offsets shouldBe listOf(0, 10, 20)
        }
    }

    "search album pagination stops at offset plus limit 1000" {
        withHarness { harness ->
            val observed = mutableListOf<Pair<Int, Int>>()
            harness.server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val url = requestUrl(request)
                    val limit = url.queryParameter("limit")?.toInt() ?: 0
                    val offset = url.queryParameter("offset")?.toInt() ?: 0
                    observed += offset to limit
                    return MockResponse()
                        .setResponseCode(200)
                        .setBody(searchAlbumPage(offset = offset, limit = limit, total = 1000))
                }
            }

            val albums = harness.labelGateway.findAlbumsBy(requestedLabel)

            albums.size shouldBe 1000
            observed shouldBe (0..990 step 10).map { it to 10 }
            observed.all { (offset, limit) -> offset + limit <= 1000 } shouldBe true
        }
    }

    "track search requests keep limit within 1..10 and depth within 1000" {
        withHarness { harness ->
            harness.enqueueJson(searchTrackBody(trackPayload()))
            harness.enqueueJson(albumPayload().toJson())

            harness.gateway.findTrackBy(ISRC)?.track shouldBe Track(
                name = "Track 1",
                isrc = ISRC,
                spotifyId = "track-1",
            )

            val request = harness.server.takeRequest()
            requestUrl(request).encodedPath shouldBe "/v1/search"
            requestUrl(request).queryParameter("type") shouldBe "track"
            val limit = queryInt(request, "limit")
            val offset = queryInt(request, "offset")
            (limit in 1..10) shouldBe true
            (offset + limit <= 1000) shouldBe true
        }
    }

    "single track lookup issues one ISRC search and one album fetch" {
        withHarness { harness ->
            harness.enqueueJson(searchTrackBody(trackPayload()))
            harness.enqueueJson(albumPayload().toJson())

            val lookup = harness.gateway.findTrackBy(ISRC)

            lookup shouldBe TrackLookup(
                track = Track(name = "Track 1", isrc = ISRC, spotifyId = "track-1"),
                label = Label.seed(
                    reportedLabel = "Label 1",
                    copyrights = setOf("2023 Label 1"),
                    ownerKeys = setOf("label 1"),
                    artistIds = setOf("artist-1"),
                ),
                artists = listOf("Artist 1"),
            )
            harness.server.requestCount shouldBe 2
            val search = harness.server.takeRequest()
            requestUrl(search).encodedPath shouldBe "/v1/search"
            requestUrl(search).queryParameter("q") shouldBe "isrc:$ISRC"
            val album = harness.server.takeRequest()
            requestUrl(album).encodedPath shouldBe "/v1/albums/album-1"
        }
    }

    "single track lookup by Spotify id fetches the track then its album" {
        withHarness { harness ->
            harness.enqueueJson(trackPayload().toJson())
            harness.enqueueJson(albumPayload().toJson())

            harness.gateway.findTrackBySpotifyId("track-1") shouldBe TrackLookup(
                track = Track(name = "Track 1", isrc = ISRC, spotifyId = "track-1"),
                label = Label.seed(
                    reportedLabel = "Label 1",
                    copyrights = setOf("2023 Label 1"),
                    ownerKeys = setOf("label 1"),
                    artistIds = setOf("artist-1"),
                ),
                artists = listOf("Artist 1"),
            )
            harness.server.requestCount shouldBe 2
            val track = harness.server.takeRequest()
            requestUrl(track).encodedPath shouldBe "/v1/tracks/track-1"
            val album = harness.server.takeRequest()
            requestUrl(album).encodedPath shouldBe "/v1/albums/album-1"
        }
    }

    "a single track lookup by Spotify id returns null on 404 without fetching an album" {
        withHarness { harness ->
            harness.server.enqueue(
                MockResponse().setResponseCode(404).setBody("""{"error":{"status":404}}"""),
            )

            harness.gateway.findTrackBySpotifyId("missing-track") shouldBe null

            harness.server.requestCount shouldBe 1
            requestUrl(harness.server.takeRequest()).encodedPath shouldBe "/v1/tracks/missing-track"
        }
    }

    "bulk album lookup splits ids into requests of at most 20" {
        withHarness { harness ->
            harness.enqueueJson("""{"albums":[]}""")
            harness.enqueueJson("""{"albums":[]}""")
            val albumIds = (1..21).map { "album-$it" }.toSet()

            harness.albumGateway.findAlbumsById(albumIds)

            val firstIds = requestUrl(harness.server.takeRequest()).queryParameter("ids").orEmpty().split(",")
            val secondIds = requestUrl(harness.server.takeRequest()).queryParameter("ids").orEmpty().split(",")
            firstIds.size shouldBe 20
            secondIds.size shouldBe 1
            harness.server.requestCount shouldBe 2
        }
    }

    "bulk track lookup splits ids into requests of at most 100" {
        withHarness { harness ->
            repeat(6) { harness.enqueueJson("""{"tracks":[]}""") }
            val trackIds = (1..101).map { "track-$it" }.toSet()

            harness.trackGateway.findTracksById(trackIds)

            val firstIds = requestUrl(harness.server.takeRequest()).queryParameter("ids").orEmpty().split(",")
            val secondIds = requestUrl(harness.server.takeRequest()).queryParameter("ids").orEmpty().split(",")
            firstIds.size shouldBe 100
            secondIds.size shouldBe 1
            harness.server.requestCount shouldBe 2
        }
    }

    "label search runs over every raw alias and display string" {
        withHarness { harness ->
            val label = Label.seed("Monstercat", ownerKeys = setOf("monstercat"))
                .copy(aliases = setOf("Monstercat", "Monstercat Records", "MC"))
            repeat(3) { harness.enqueueJson(searchAlbumBody(emptyList())) }

            harness.labelGateway.findAlbumsBy(label) shouldBe emptySet()

            val queries = List(3) { requestUrl(harness.server.takeRequest()).queryParameter("q") }
            queries shouldBe listOf(
                "label:\"Monstercat\"",
                "label:\"MC\"",
                "label:\"Monstercat Records\"",
            )
        }
    }

    "artist albums page through Get Artist's Albums with the release groups included" {
        withHarness { harness ->
            val total = 51
            harness.enqueueJson(artistAlbumsBody(offset = 0, limit = 50, total = total))
            harness.enqueueJson(artistAlbumsBody(offset = 50, limit = 50, total = total))

            harness.artistGateway.findAlbumsByArtist("artist-1").size shouldBe total

            val first = harness.server.takeRequest()
            val second = harness.server.takeRequest()
            requestUrl(first).encodedPath shouldBe "/v1/artists/artist-1/albums"
            requestUrl(first).queryParameter("include_groups") shouldBe "album,single,compilation"
            requestUrl(first).queryParameter("limit") shouldBe "50"
            requestUrl(first).queryParameter("offset") shouldBe "0"
            requestUrl(second).queryParameter("offset") shouldBe "50"
        }
    }

    "filters null slots from bulk album and track responses" {
        withHarness { harness ->
            harness.enqueueJson(searchAlbumBody(listOf(searchAlbumPayload())))
            harness.enqueueJson(bulkAlbumsBody(albumPayload(), null))
            harness.enqueueJson(bulkTracksBody(trackPayload(), null))

            harness.gateway.searchAlbums(requestedLabel, WIDE_INTERVAL) shouldBe setOf(
                Album(
                    albumId = "album-1",
                    name = "Album 1",
                    releaseDate = ReleaseDate.parse("2023-06-01"),
                    albumType = "album",
                    tracks = setOf(Track(name = "Track 1", isrc = ISRC, spotifyId = "track-1")),
                    reportedLabel = "Label 1",
                    ownerKeys = setOf("label 1"),
                    artistIds = setOf("artist-1"),
                    artistNames = listOf("Artist 1"),
                ),
            )
        }
    }
})

private const val ISRC = "USXXX9900001"

private val WIDE_INTERVAL = CatalogInterval(
    since = Instant.parse("2000-01-01T00:00:00Z"),
    until = Instant.parse("2100-01-01T00:00:00Z"),
)

private class ContractHarness : AutoCloseable {
    val server = MockWebServer().also { it.start() }
    private val spotifyAuth = mockk<SpotifyAuth>()
    private val spotifyUserAuth = mockk<SpotifyUserAuth>()
    val clock: Clock = Clock.fixed(Instant.parse("2027-01-01T12:00:00Z"), ZoneOffset.UTC)
    private val config = SpotifyConfig(
        clientId = "client-id",
        clientSecret = "client-secret",
        authUri = server.url("/api/token").toString(),
        apiUri = "http://${server.hostName}:${server.port}",
    )
    private val spotifyHttpClient = SpotifyHttpClient(
        rafaHttp = RafaHttp(OkHttpClient.Builder().retryOnConnectionFailure(false).build()),
        clock = clock,
        sleeper = Sleeper {},
        jitter = JitterSource { 0L },
    )
    val albumGateway = SpotifyAlbumGateway(spotifyAuth, config, spotifyHttpClient)
    val trackGateway = SpotifyTrackGateway(spotifyAuth, config, spotifyHttpClient)
    val labelGateway = SpotifyLabelGateway(spotifyAuth, config, spotifyHttpClient)
    val artistGateway = SpotifyArtistGateway(spotifyAuth, config, spotifyHttpClient)
    val gateway = SpotifyGateway(trackGateway, albumGateway, labelGateway, artistGateway)
    val playlistGateway = SpotifyUserPlaylistGateway(config, spotifyUserAuth, spotifyHttpClient)

    init {
        every { spotifyAuth.withToken<Any?>(any()) } answers {
            firstArg<Function1<String, Any?>>().invoke("app-token")
        }
        every { spotifyUserAuth.withFreshAccessToken<Any?>(any()) } answers {
            firstArg<Function1<String, Any?>>().invoke("user-token")
        }
    }

    fun enqueueJson(body: String) {
        server.enqueue(MockResponse().setResponseCode(200).setBody(body))
    }

    override fun close() = server.shutdown()
}

private fun withHarness(block: (ContractHarness) -> Unit) {
    val harness = ContractHarness()
    try {
        block(harness)
    } finally {
        harness.close()
    }
}

private fun searchTrackBody(item: Map<String, Any?>): String = mapOf(
    "tracks" to mapOf(
        "items" to listOf(item),
        "limit" to 10,
        "offset" to 0,
        "total" to 1,
    ),
    "albums" to mapOf(
        "items" to emptyList<Any>(),
        "limit" to 10,
        "offset" to 0,
        "total" to 0,
    ),
).toJson()

private fun searchAlbumBody(items: List<Map<String, Any?>>, total: Int = items.size): String = mapOf(
    "albums" to mapOf(
        "items" to items,
        "limit" to 10,
        "offset" to 0,
        "total" to total,
    ),
    "tracks" to mapOf(
        "items" to emptyList<Any>(),
        "limit" to 10,
        "offset" to 0,
        "total" to 0,
    ),
).toJson()

private fun bulkAlbumsBody(vararg albums: Map<String, Any?>?): String =
    mapOf("albums" to albums.toList()).toJson()

private fun bulkTracksBody(vararg tracks: Map<String, Any?>?): String =
    mapOf("tracks" to tracks.toList()).toJson()

private fun playlistItemsBody(
    ids: List<String?>,
    total: Int = ids.size,
    offset: Int = 0,
): String = mapOf(
    "items" to ids.map { id ->
        mapOf(
            "added_at" to "1970-01-01T00:00:00Z",
            "track" to id?.let { mapOf("id" to it) },
        )
    },
    "total" to total,
    "limit" to ids.size,
    "offset" to offset,
).toJson()

private fun searchAlbumPage(offset: Int, limit: Int, total: Int): String {
    val items = (offset until minOf(offset + limit, total)).map { index ->
        mapOf(
            "id" to "album-$index",
            "name" to "Album $index",
            "release_date" to "2023-06-01",
        )
    }
    return searchAlbumBody(items, total = total)
}

private data class PlaylistBody(val uris: List<String> = emptyList())

private fun addUris(request: RecordedRequest): List<String> =
    sharedJsonMapper.readValue(request.body.readUtf8(), PlaylistBody::class.java).uris

private fun requestUrl(request: RecordedRequest): okhttp3.HttpUrl = checkNotNull(request.requestUrl)

private fun queryInt(request: RecordedRequest, name: String): Int =
    checkNotNull(requestUrl(request).queryParameter(name)).toInt()

private fun searchAlbumPayload(): Map<String, Any?> = mapOf(
    "id" to "album-1",
    "name" to "Album 1",
    "release_date" to "2023-06-01",
)

private fun trackPayload(
    id: String? = "track-1",
    name: String? = "Track 1",
    isrc: String? = ISRC,
    albumId: String? = "album-1",
    artists: List<Map<String, Any?>>? = listOf(mapOf("id" to "artist-1", "name" to "Artist 1")),
): Map<String, Any?> = buildMap {
    if (id != null) put("id", id)
    if (name != null) put("name", name)
    if (artists != null) put("artists", artists)
    if (isrc != null) put("external_ids", mapOf("isrc" to isrc))
    if (albumId != null) {
        put("album", mapOf("id" to albumId, "name" to "Album 1", "release_date" to "2023-06-01"))
    }
}

private fun albumPayload(
    id: String? = "album-1",
    name: String? = "Album 1",
    label: String? = "Label 1",
    copyrights: List<String>? = listOf("2023 Label 1"),
    releaseDate: String? = "2023-06-01",
    albumType: String? = "album",
    tracks: List<Map<String, Any?>?>? = listOf(trackPayload()),
): Map<String, Any?> = buildMap {
    if (id != null) put("id", id)
    if (name != null) put("name", name)
    if (label != null) put("label", label)
    if (copyrights != null) put("copyrights", copyrights.map { mapOf("text" to it, "type" to "P") })
    if (releaseDate != null) put("release_date", releaseDate)
    if (albumType != null) put("album_type", albumType)
    if (tracks != null) put("tracks", mapOf("items" to tracks))
}

private fun artistAlbumsBody(offset: Int, limit: Int, total: Int): String {
    val items = (offset until minOf(offset + limit, total)).map { index ->
        mapOf(
            "id" to "artist-album-$index",
            "name" to "Artist Album $index",
            "release_date" to "2023-06-01",
            "album_type" to "album",
        )
    }
    return mapOf(
        "items" to items,
        "limit" to limit,
        "offset" to offset,
        "total" to total,
    ).toJson()
}
