package com.rafaelfo.labelfollower.integration

import com.rafaelfo.labelfollower.integrations.httputils.sharedJsonMapper
import com.rafaelfo.labelfollower.models.Album
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.ReleaseDate
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.usecases.OurInfoGateway
import com.rafaelfo.labelfollower.usecases.PlaylistRunGateway
import com.rafaelfo.labelfollower.usecases.TrackRecorder
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import tools.jackson.databind.JsonNode
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

// Full-stack consolidation coverage: real HTTP on the harness port, real MySQL through the
// shared container, and the real Spotify adapters pointed at the in-process SpotifyStubExtension.
// The spec walks the failure paths that the unit and controller specs can only assert against
// mocks — authentication, partial failure, concurrent claims, playlist recovery and retry.
@Tags("integration")
@IntegrationTest
class ConsolidationIntegrationTest : StringSpec({

    val stub = SpotifyStubExtension.stub

    "fails fast with 401 unauthenticated and never reads the catalog or creates a playlist" {
        stub.reset(mapOf("Monstercat" to listOf(monstercatAlbum())))
        seedLabel("Monstercat")

        val response = postConsolidate()

        response.statusCode() shouldBe 401
        response.contentType() shouldStartWith "application/problem+json"
        val body = response.json()
        body["type"].asString() shouldBe "about:blank"
        body["title"].asString() shouldBe "Unauthenticated"
        body["status"].asInt() shouldBe 401
        body["detail"].asString() shouldBe "Authentication is required."
        body["instance"].asString() shouldBe "/consolidate"
        body["code"].asString() shouldBe "unauthenticated"
        body.get("outcomes") shouldBe null
        stub.requestCount() shouldBe 0
    }

    "returns 502 partial_failure at playlist_add then resumes the open run and completes on retry" {
        stub.reset(mapOf("Monstercat" to listOf(monstercatAlbum())))
        val label = seedLabel("Monstercat")
        connectSpotify()
        stub.addFault(ErrorFault(StubOperation.PLAYLIST_ADD))

        val first = postConsolidate()

        first.statusCode() shouldBe 502
        first.contentType() shouldStartWith "application/problem+json"
        val problem = first.json()
        problem["type"].asString() shouldBe "about:blank"
        problem["title"].asString() shouldBe "Partial Failure"
        problem["status"].asInt() shouldBe 502
        problem["detail"].asString() shouldBe "Some labels failed to consolidate."
        problem["instance"].asString() shouldBe "/consolidate"
        problem["code"].asString() shouldBe "partial_failure"
        problem["outcomes"].size() shouldBe 1
        val failed = problem["outcomes"][0]
        failed["label"].asString() shouldBe "Monstercat"
        failed["status"].asString() shouldBe "failed"
        failed["newTrackCount"].asInt() shouldBe 1
        failed["playlistId"].asString() shouldBe "playlist-1"
        failed["failedStage"].asString() shouldBe "playlist_add"
        failed["error"]["code"].asString() shouldBe "upstream_error"
        failed["error"]["detail"].asString() shouldBe "The upstream service failed to respond."
        getBean<OurInfoGateway>().knownTrackIsrcs(label.canonicalName) shouldBe emptySet()

        val second = postConsolidate()

        second.statusCode() shouldBe 200
        val resumed = second.json()["outcomes"][0]
        resumed["label"].asString() shouldBe "Monstercat"
        resumed["status"].asString() shouldBe "succeeded"
        resumed["newTrackCount"].asInt() shouldBe 1
        resumed["playlistId"].asString() shouldBe "playlist-1"
        resumed.get("failedStage").isNull shouldBe true
        resumed.get("error").isNull shouldBe true
        stub.createdPlaylistIds() shouldBe listOf("playlist-1")
        stub.playlistUris("playlist-1") shouldBe listOf("spotify:track:track-mon-1")
        getBean<OurInfoGateway>().knownTrackIsrcs(label.canonicalName) shouldBe setOf("CAMON2300001")
        getBean<PlaylistRunGateway>().findOpenRun(label) shouldBe null
    }

    "returns per-label outcomes on 502 partial_failure when one label fails and the other succeeds" {
        stub.reset(
            mapOf(
                "Monstercat" to listOf(monstercatAlbum()),
                "NCS" to listOf(ncsAlbum()),
            ),
        )
        val monstercat = seedLabel("Monstercat")
        val ncs = seedLabel("NCS")
        connectSpotify()
        stub.addFault(ErrorFault(StubOperation.PLAYLIST_CREATE, label = "Monstercat"))

        val response = postConsolidate()

        response.statusCode() shouldBe 502
        val problem = response.json()
        problem["code"].asString() shouldBe "partial_failure"
        problem["outcomes"].size() shouldBe 2
        val outcomes = problem["outcomes"].values().associateBy { it["label"].asString() }
        val failed = outcomes.getValue("Monstercat")
        failed["status"].asString() shouldBe "failed"
        failed["newTrackCount"].asInt() shouldBe 0
        failed.get("playlistId").isNull shouldBe true
        failed["failedStage"].asString() shouldBe "playlist_create"
        failed["error"]["code"].asString() shouldBe "upstream_error"
        failed["error"]["detail"].asString() shouldBe "The upstream service failed to respond."
        val succeeded = outcomes.getValue("NCS")
        succeeded["status"].asString() shouldBe "succeeded"
        succeeded["newTrackCount"].asInt() shouldBe 1
        succeeded["playlistId"].asString() shouldBe "playlist-1"
        succeeded.get("failedStage").isNull shouldBe true
        succeeded.get("error").isNull shouldBe true
        stub.createdPlaylistIds() shouldBe listOf("playlist-1")
        getBean<OurInfoGateway>().knownTrackIsrcs(monstercat.canonicalName) shouldBe emptySet()
        getBean<OurInfoGateway>().knownTrackIsrcs(ncs.canonicalName) shouldBe setOf("USNC10000001")
    }

    "returns 409 conflict to a second concurrent request while the first holds the live claim" {
        stub.reset(mapOf("Monstercat" to listOf(monstercatAlbum())))
        seedLabel("Monstercat")
        connectSpotify()
        val arrived = CountDownLatch(1)
        val release = CountDownLatch(1)
        stub.addFault(HoldFault(StubOperation.PLAYLIST_ADD, arrived = arrived, release = release))
        val executor = Executors.newSingleThreadExecutor()
        try {
            val firstFuture = executor.submit<HttpResponse<String>> { postConsolidate() }
            arrived.await(5, TimeUnit.SECONDS) shouldBe true

            val second = postConsolidate()

            second.statusCode() shouldBe 409
            second.contentType() shouldStartWith "application/problem+json"
            val conflict = second.json()
            conflict["status"].asInt() shouldBe 409
            conflict["title"].asString() shouldBe "Conflict"
            conflict["detail"].asString() shouldBe "The request conflicts with the current state of the resource."
            conflict["instance"].asString() shouldBe "/consolidate"
            conflict["code"].asString() shouldBe "conflict"
            conflict.get("outcomes") shouldBe null

            release.countDown()
            val first = firstFuture.get(10, TimeUnit.SECONDS)

            first.statusCode() shouldBe 200
            val succeeded = first.json()["outcomes"][0]
            succeeded["status"].asString() shouldBe "succeeded"
            succeeded["newTrackCount"].asInt() shouldBe 1
            succeeded["playlistId"].asString() shouldBe "playlist-1"
            stub.createdPlaylistIds() shouldBe listOf("playlist-1")
            stub.playlistUris("playlist-1") shouldBe listOf("spotify:track:track-mon-1")
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    "starts a fresh run and playlist when the resumed playlist is gone" {
        stub.reset(mapOf("Monstercat" to listOf(monstercatAlbum())))
        val label = seedLabel("Monstercat")
        connectSpotify()
        stub.addFault(ErrorFault(StubOperation.PLAYLIST_ADD))
        postConsolidate().statusCode() shouldBe 502
        stub.addFault(ErrorFault(StubOperation.PLAYLIST_READ, status = 404))

        val response = postConsolidate()

        response.statusCode() shouldBe 200
        val outcome = response.json()["outcomes"][0]
        outcome["label"].asString() shouldBe "Monstercat"
        outcome["status"].asString() shouldBe "succeeded"
        outcome["newTrackCount"].asInt() shouldBe 1
        outcome["playlistId"].asString() shouldBe "playlist-2"
        stub.createdPlaylistIds() shouldBe listOf("playlist-1", "playlist-2")
        stub.playlistUris("playlist-2") shouldBe listOf("spotify:track:track-mon-1")
        getBean<OurInfoGateway>().knownTrackIsrcs(label.canonicalName) shouldBe setOf("CAMON2300001")
        getBean<PlaylistRunGateway>().findOpenRun(label) shouldBe null
    }

    "surfaces a recorded orphan track into the first label playlist and reruns with no new tracks" {
        stub.reset(mapOf("Monstercat" to listOf(monstercatAlbum())))
        val label = seedLabel("Monstercat")
        getBean<TrackRecorder>().record(label, setOf(monstercatAlbum().toDomain()))
        connectSpotify()

        val first = postConsolidate()

        first.statusCode() shouldBe 200
        val outcome = first.json()["outcomes"][0]
        outcome["label"].asString() shouldBe "Monstercat"
        outcome["status"].asString() shouldBe "succeeded"
        outcome["newTrackCount"].asInt() shouldBe 1
        outcome["playlistId"].asString() shouldBe "playlist-1"
        outcome.get("failedStage").isNull shouldBe true
        outcome.get("error").isNull shouldBe true
        stub.createdPlaylistIds() shouldBe listOf("playlist-1")
        stub.playlistName("playlist-1") shouldBe "Monstercat"
        stub.playlistUris("playlist-1") shouldBe listOf("spotify:track:track-mon-1")
        getBean<OurInfoGateway>().getLabelBy("Monstercat")?.playlistId shouldBe "playlist-1"

        val rerun = postConsolidate()

        rerun.statusCode() shouldBe 200
        val rerunOutcome = rerun.json()["outcomes"][0]
        rerunOutcome["label"].asString() shouldBe "Monstercat"
        rerunOutcome["status"].asString() shouldBe "no_new_tracks"
        rerunOutcome["newTrackCount"].asInt() shouldBe 0
        rerunOutcome.get("playlistId").isNull shouldBe true
        stub.createdPlaylistIds() shouldBe listOf("playlist-1")
        stub.playlistUris("playlist-1") shouldBe listOf("spotify:track:track-mon-1")
        getBean<OurInfoGateway>().getLabelBy("Monstercat")?.playlistId shouldBe "playlist-1"
    }

    "appends a new release to the same label playlist on a later run" {
        stub.reset(mapOf("Monstercat" to listOf(monstercatAlbum())))
        seedLabel("Monstercat")
        connectSpotify()

        postConsolidate().statusCode() shouldBe 200
        stub.addAlbums("Monstercat", listOf(monstercatAlbum2()))

        val second = postConsolidate()

        second.statusCode() shouldBe 200
        val outcome = second.json()["outcomes"][0]
        outcome["status"].asString() shouldBe "succeeded"
        outcome["newTrackCount"].asInt() shouldBe 1
        outcome["playlistId"].asString() shouldBe "playlist-1"
        stub.createdPlaylistIds() shouldBe listOf("playlist-1")
        stub.playlistUris("playlist-1") shouldBe listOf(
            "spotify:track:track-mon-1",
            "spotify:track:track-mon-2",
        )
    }

    "recreates a deleted label playlist with only the newly discovered tracks" {
        stub.reset(mapOf("Monstercat" to listOf(monstercatAlbum())))
        seedLabel("Monstercat")
        connectSpotify()

        postConsolidate().statusCode() shouldBe 200
        stub.addAlbums("Monstercat", listOf(monstercatAlbum2()))
        stub.deletePlaylist("playlist-1")

        val response = postConsolidate()

        response.statusCode() shouldBe 200
        val outcome = response.json()["outcomes"][0]
        outcome["status"].asString() shouldBe "succeeded"
        outcome["newTrackCount"].asInt() shouldBe 1
        outcome["playlistId"].asString() shouldBe "playlist-2"
        stub.createdPlaylistIds() shouldBe listOf("playlist-1", "playlist-2")
        stub.playlistName("playlist-2") shouldBe "Monstercat"
        stub.playlistUris("playlist-2") shouldBe listOf("spotify:track:track-mon-2")
        getBean<OurInfoGateway>().getLabelBy("Monstercat")?.playlistId shouldBe "playlist-2"

        val rerun = postConsolidate()

        rerun.statusCode() shouldBe 200
        rerun.json()["outcomes"][0]["status"].asString() shouldBe "no_new_tracks"
        stub.playlistUris("playlist-2") shouldBe listOf("spotify:track:track-mon-2")
    }

    "leaves the run open on a recording failure and the next attempt reconciles, adds nothing and completes" {
        stub.reset(mapOf("Monstercat" to listOf(monstercatAlbum())))
        val label = seedLabel("Monstercat")
        connectSpotify()
        createFailingTrackTrigger()
        try {
            val first = postConsolidate()

            first.statusCode() shouldBe 502
            val failed = first.json()["outcomes"][0]
            failed["status"].asString() shouldBe "failed"
            failed["newTrackCount"].asInt() shouldBe 1
            failed["playlistId"].asString() shouldBe "playlist-1"
            failed["failedStage"].asString() shouldBe "record"
            failed["error"]["code"].asString() shouldBe "domain_error"
            getBean<OurInfoGateway>().knownTrackIsrcs(label.canonicalName) shouldBe emptySet()
            getBean<PlaylistRunGateway>().findOpenRun(label)?.playlistId shouldBe "playlist-1"
        } finally {
            dropFailingTrackTrigger()
        }

        val second = postConsolidate()

        second.statusCode() shouldBe 200
        val resumed = second.json()["outcomes"][0]
        resumed["status"].asString() shouldBe "succeeded"
        resumed["newTrackCount"].asInt() shouldBe 1
        resumed["playlistId"].asString() shouldBe "playlist-1"
        getBean<OurInfoGateway>().knownTrackIsrcs(label.canonicalName) shouldBe setOf("CAMON2300001")
        getBean<PlaylistRunGateway>().findOpenRun(label) shouldBe null
        stub.playlistUris("playlist-1") shouldBe listOf("spotify:track:track-mon-1")
        stub.requests().count { it.method == "POST" && it.path == "/v1/playlists/playlist-1/items" } shouldBe 1
    }
})

private suspend fun seedLabel(name: String): Label {
    val label = Label.seed(name)
    getBean<TrackRecorder>().record(label, emptySet())
    return label
}

private fun recentDate(): String = LocalDate.now(ZoneOffset.UTC).minusDays(1).toString()

private fun monstercatAlbum() = StubAlbum(
    id = "album-mon-1",
    name = "Monstercat Instinct Vol. 1",
    releaseDate = recentDate(),
    tracks = listOf(
        StubTrack(id = "track-mon-1", name = "Monstercat Instinct One", isrc = "CAMON2300001"),
    ),
)

private fun monstercatAlbum2() = StubAlbum(
    id = "album-mon-2",
    name = "Monstercat Instinct Vol. 2",
    releaseDate = recentDate(),
    tracks = listOf(
        StubTrack(id = "track-mon-2", name = "Monstercat Instinct Two", isrc = "CAMON2300002"),
    ),
)

private fun ncsAlbum() = StubAlbum(
    id = "album-ncs-1",
    name = "NCS Releases Vol. 1",
    releaseDate = recentDate(),
    tracks = listOf(
        StubTrack(id = "track-ncs-1", name = "NCS Track One", isrc = "USNC10000001"),
    ),
)

private fun StubAlbum.toDomain(): Album = Album(
    albumId = id,
    name = name,
    releaseDate = ReleaseDate.parse(releaseDate),
    albumType = albumType,
    tracks = tracks.map { Track(name = it.name, isrc = it.isrc, spotifyId = it.id) }.toSet(),
    reportedLabel = "",
    ownerKeys = emptySet(),
    artistIds = emptySet(),
    artistNames = emptyList(),
)

private fun baseUrl(): String = "http://localhost:${System.getProperty("server.port")}"

private fun postConsolidate(): HttpResponse<String> = HttpClient.newHttpClient().send(
    HttpRequest.newBuilder(URI.create("${baseUrl()}/consolidate"))
        .POST(HttpRequest.BodyPublishers.noBody())
        .build(),
    HttpResponse.BodyHandlers.ofString(),
)

private fun connectSpotify() {
    val request = HttpRequest.newBuilder(URI.create("${baseUrl()}/auth/spotify/exchange"))
        .header("Content-Type", "application/json")
        .POST(
            HttpRequest.BodyPublishers.ofString(
                """{"code":"stub-code","redirectUri":"http://localhost/callback"}""",
            ),
        )
        .build()
    val response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())
    response.statusCode() shouldBe 200
}

private fun HttpResponse<String>.json(): JsonNode = sharedJsonMapper.readTree(body())

private fun HttpResponse<String>.contentType(): String =
    headers().firstValue("Content-Type").orElse("")

private fun createFailingTrackTrigger() {
    transaction {
        exec(
            "CREATE TRIGGER fail_track_insert BEFORE INSERT ON track FOR EACH ROW " +
                "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'simulated recording failure'",
        )
    }
}

private fun dropFailingTrackTrigger() {
    transaction {
        exec("DROP TRIGGER IF EXISTS fail_track_insert")
    }
}
