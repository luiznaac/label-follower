package com.rafaelfo.labelfollower.integration

import com.rafaelfo.labelfollower.integrations.httputils.sharedJsonMapper
import com.rafaelfo.labelfollower.models.SoundeoConfig
import com.rafaelfo.labelfollower.models.SoundeoOutcome
import com.rafaelfo.labelfollower.models.SoundeoTrackOutcome
import com.rafaelfo.labelfollower.usecases.SoundeoCheckStore
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldStartWith
import tools.jackson.databind.JsonNode
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

// Full-stack Soundeo playlist configuration over real HTTP, MySQL and the Spotify stub: the
// read-scope status/reconnect path, unauthenticated/malformed/not-found failures, live lookup,
// save validation and persistence, and the null name/count per-ref fallback on reload.
@Tags("integration")
@IntegrationTest
class SoundeoIntegrationTest : StringSpec({

    val stub = SpotifyStubExtension.stub
    val soundeo = SoundeoStubExtension.stub
    val sourceId = "4pX2kL9sQe7mN1vT8wYb3C"
    val inSoundeoId = "7rB5nM3dF6hJ2kP9xQwZ4e"
    val notInSoundeoId = "2sW8cV4gT1yH6uJ3zXaN7m"
    val playlists = mapOf(
        sourceId to StubPlaylist(sourceId, "pick", 132),
        inSoundeoId to StubPlaylist(inSoundeoId, "in soundeo", 57),
        notInSoundeoId to StubPlaylist(notInSoundeoId, "not in soundeo", 75),
    )
    val modifyOnlyScopes = "playlist-modify-public playlist-modify-private"

    "reports the read-scope grant and rejects Soundeo calls until the account reconnects with them" {
        stub.reset(grantedScopes = modifyOnlyScopes)

        val before = get("/auth/spotify/status")
        before.statusCode() shouldBe 200
        before.json()["connected"].asBoolean() shouldBe false
        before.json()["hasPlaylistReadScopes"].asBoolean() shouldBe false

        connectSpotify()

        val connected = get("/auth/spotify/status")
        connected.statusCode() shouldBe 200
        connected.json()["connected"].asBoolean() shouldBe true
        connected.json()["hasPlaylistReadScopes"].asBoolean() shouldBe false

        val rejected = get("/soundeo/config")
        rejected.statusCode() shouldBe 403
        rejected.contentType() shouldStartWith "application/problem+json"
        rejected.json()["code"].asString() shouldBe "insufficient_scope"

        val runRejected = postRun()
        runRejected.statusCode() shouldBe 403
        runRejected.json()["code"].asString() shouldBe "insufficient_scope"

        stub.reset(playlists = playlists)
        connectSpotify()

        val reconnected = get("/auth/spotify/status")
        reconnected.json()["hasPlaylistReadScopes"].asBoolean() shouldBe true
        val config = get("/soundeo/config")
        config.statusCode() shouldBe 200
        config.json()["configured"].asBoolean() shouldBe false
    }

    "requires a Spotify login on every Soundeo endpoint" {
        stub.reset(playlists = playlists)

        val config = get("/soundeo/config")
        config.statusCode() shouldBe 401
        config.json()["code"].asString() shouldBe "unauthenticated"

        val lookup = get("/soundeo/playlist/$sourceId")
        lookup.statusCode() shouldBe 401
        lookup.json()["code"].asString() shouldBe "unauthenticated"

        val save = putConfig(sourceId, inSoundeoId, notInSoundeoId)
        save.statusCode() shouldBe 401
        save.json()["code"].asString() shouldBe "unauthenticated"

        val run = postRun()
        run.statusCode() shouldBe 401
        run.json()["code"].asString() shouldBe "unauthenticated"

        val latest = get("/soundeo/run/latest")
        latest.statusCode() shouldBe 401
        latest.json()["code"].asString() shouldBe "unauthenticated"
    }

    "looks a playlist up live and reports not-found and malformed ids" {
        stub.reset(playlists = playlists)
        connectSpotify()

        val found = get("/soundeo/playlist/$sourceId")
        found.statusCode() shouldBe 200
        found.json()["id"].asString() shouldBe sourceId
        found.json()["name"].asString() shouldBe "pick"
        found.json()["trackCount"].asInt() shouldBe 132

        val missing = get("/soundeo/playlist/aaaaaaaaaaaaaaaaaaaaaa")
        missing.statusCode() shouldBe 404
        missing.contentType() shouldStartWith "application/problem+json"
        missing.json()["code"].asString() shouldBe "resource_not_found"

        val malformed = get("/soundeo/playlist/bad")
        malformed.statusCode() shouldBe 400
        malformed.json()["code"].asString() shouldBe "invalid_argument"
        malformed.json()["field"].asString() shouldBe "playlistId"

        stub.reset(playlists = playlists, forbiddenPlaylists = setOf(sourceId))
        val inaccessible = get("/soundeo/playlist/$sourceId")
        inaccessible.statusCode() shouldBe 404
        inaccessible.json()["code"].asString() shouldBe "resource_not_found"

        val inaccessibleSave = putConfig(sourceId, inSoundeoId, notInSoundeoId)
        inaccessibleSave.statusCode() shouldBe 400
        inaccessibleSave.json()["code"].asString() shouldBe "invalid_argument"
        inaccessibleSave.json()["field"].asString() shouldBe "sourcePlaylistId"
    }

    "validates, persists and reads back the configuration with live refs" {
        stub.reset(playlists = playlists)
        connectSpotify()

        val unconfigured = get("/soundeo/config")
        unconfigured.json()["configured"].asBoolean() shouldBe false
        unconfigured.json().get("source").isNull shouldBe true

        val duplicate = putConfig(sourceId, sourceId, notInSoundeoId)
        duplicate.statusCode() shouldBe 400
        duplicate.json()["code"].asString() shouldBe "invalid_argument"
        duplicate.json()["field"].asString() shouldBe "inSoundeoPlaylistId"

        val missing = putConfig(sourceId, inSoundeoId, "aaaaaaaaaaaaaaaaaaaaaa")
        missing.statusCode() shouldBe 400
        missing.json()["code"].asString() shouldBe "invalid_argument"
        missing.json()["field"].asString() shouldBe "notInSoundeoPlaylistId"

        val saved = putConfig(sourceId, inSoundeoId, notInSoundeoId)
        saved.statusCode() shouldBe 200
        saved.json()["configured"].asBoolean() shouldBe true
        saved.json()["source"]["id"].asString() shouldBe sourceId
        saved.json()["source"]["name"].asString() shouldBe "pick"
        saved.json()["source"]["trackCount"].asInt() shouldBe 132
        saved.json()["inSoundeo"]["name"].asString() shouldBe "in soundeo"
        saved.json()["notInSoundeo"]["trackCount"].asInt() shouldBe 75

        val reloaded = get("/soundeo/config")
        reloaded.statusCode() shouldBe 200
        reloaded.json()["configured"].asBoolean() shouldBe true
        reloaded.json()["source"]["name"].asString() shouldBe "pick"
        reloaded.json()["inSoundeo"]["name"].asString() shouldBe "in soundeo"
        reloaded.json()["notInSoundeo"]["name"].asString() shouldBe "not in soundeo"

        getBean<SoundeoCheckStore>().findConfig() shouldBe
            SoundeoConfig(sourceId, inSoundeoId, notInSoundeoId)
    }

    "yields null name and count for a stored playlist that fails to resolve on reload" {
        stub.reset(playlists = playlists)
        connectSpotify()
        putConfig(sourceId, inSoundeoId, notInSoundeoId).statusCode() shouldBe 200

        stub.reset(playlists = playlists - inSoundeoId)

        val reloaded = get("/soundeo/config")

        reloaded.statusCode() shouldBe 200
        reloaded.json()["configured"].asBoolean() shouldBe true
        reloaded.json()["source"]["name"].asString() shouldBe "pick"
        reloaded.json()["inSoundeo"]["id"].asString() shouldBe inSoundeoId
        reloaded.json()["inSoundeo"].get("name").isNull shouldBe true
        reloaded.json()["inSoundeo"].get("trackCount").isNull shouldBe true
        reloaded.json()["notInSoundeo"]["name"].asString() shouldBe "not in soundeo"
    }

    "runs the Soundeo check end to end, moving add-before-remove and collapsing duplicates" {
        stub.reset(playlists = happyPathPlaylists())
        soundeo.reset(
            rowsByQuery = mapOf(
                "One Night Technogen" to listOf(
                    StubSoundeoRow("Technogen", "One Night (Original Mix)", "/track/111.html"),
                ),
                "Missing Song Other Artist" to emptyList(),
                "Already There Existing Artist" to listOf(
                    StubSoundeoRow("Existing Artist", "Already There", "/track/222.html"),
                ),
            ),
        )
        connectSpotify()
        putConfig(sourceId, inSoundeoId, notInSoundeoId).statusCode() shouldBe 200

        val response = postRun()

        response.statusCode() shouldBe 200
        val body = response.json()
        body["status"].asString() shouldBe "complete"
        body["counts"]["inSoundeo"].asInt() shouldBe 2
        body["counts"]["notInSoundeo"].asInt() shouldBe 1
        body["counts"]["unresolved"].asInt() shouldBe 0
        val outcomes = body["outcomes"].values().associateBy { it["spotifyId"].asString() }
        outcomes.size shouldBe 3
        val matched = outcomes.getValue("track-in")
        matched["name"].asString() shouldBe "One Night (Extended Mix)"
        matched["artists"][0].asString() shouldBe "Technogen"
        matched["outcome"].asString() shouldBe "in_soundeo"
        matched["soundeoUrl"].asString() shouldBe
            "${System.getProperty("SOUNDEO_BASE_URI")}/track/111.html"
        matched.get("reason").isNull shouldBe true
        outcomes.getValue("track-out")["outcome"].asString() shouldBe "not_in_soundeo"
        outcomes.getValue("track-existing")["outcome"].asString() shouldBe "in_soundeo"

        stub.playlistUris(sourceId) shouldBe emptyList()
        stub.playlistUris(inSoundeoId) shouldBe listOf(
            "spotify:track:track-existing",
            "spotify:track:track-in",
        )
        stub.playlistUris(notInSoundeoId) shouldBe listOf("spotify:track:track-out")

        val latest = get("/soundeo/run/latest")
        latest.statusCode() shouldBe 200
        val latestRun = latest.json()["run"]
        latestRun["id"].asInt() shouldBe body["id"].asInt()
        latestRun["status"].asString() shouldBe "complete"
        latestRun["counts"]["inSoundeo"].asInt() shouldBe 2
        latestRun["outcomes"].size() shouldBe 3
        latestRun["outcomes"].values().single { it["spotifyId"].asString() == "track-in" }["soundeoUrl"]
            .asString() shouldBe "${System.getProperty("SOUNDEO_BASE_URI")}/track/111.html"
    }

    "leaves an unresolved track in the source and returns the latest run board after reload" {
        stub.reset(playlists = unresolvedPlaylists())
        soundeo.reset(
            rowsByQuery = mapOf("Missing Song Other Artist" to emptyList()),
            unparseableQueries = setOf("Broken Lookup Broken Artist"),
        )
        connectSpotify()
        putConfig(sourceId, inSoundeoId, notInSoundeoId).statusCode() shouldBe 200

        val response = postRun()

        response.statusCode() shouldBe 200
        val body = response.json()
        body["counts"]["unresolved"].asInt() shouldBe 1
        body["counts"]["notInSoundeo"].asInt() shouldBe 1
        val unresolved = body["outcomes"].values()
            .single { it["spotifyId"].asString() == "track-unresolved" }
        unresolved["outcome"].asString() shouldBe "unresolved"
        unresolved["reason"].asString() shouldBe "unparseable_page"
        unresolved.get("soundeoUrl").isNull shouldBe true
        stub.playlistUris(sourceId) shouldBe listOf("spotify:track:track-unresolved")
        stub.playlistUris(notInSoundeoId) shouldBe listOf("spotify:track:track-out")

        val latest = get("/soundeo/run/latest")
        latest.statusCode() shouldBe 200
        latest.json()["run"]["counts"]["unresolved"].asInt() shouldBe 1
    }

    "rejects a run when unconfigured or while a live run claim is in flight" {
        stub.reset(playlists = happyPathPlaylists())
        soundeo.reset()
        connectSpotify()

        val unconfigured = postRun()

        unconfigured.statusCode() shouldBe 409
        unconfigured.contentType() shouldStartWith "application/problem+json"
        unconfigured.json()["code"].asString() shouldBe "soundeo_not_configured"

        putConfig(sourceId, inSoundeoId, notInSoundeoId).statusCode() shouldBe 200
        getBean<SoundeoCheckStore>().createRun()

        val conflict = postRun()

        conflict.statusCode() shouldBe 409
        conflict.json()["code"].asString() shouldBe "conflict"
        stub.playlistUris(sourceId).size shouldBe 4
        soundeo.searches().isEmpty() shouldBe true
    }

    "fails the whole run with soundeo_unavailable before touching any track when Soundeo credentials are rejected" {
        stub.reset(playlists = happyPathPlaylists())
        soundeo.reset(rejectLogin = true)
        connectSpotify()
        putConfig(sourceId, inSoundeoId, notInSoundeoId).statusCode() shouldBe 200

        val response = postRun()

        response.statusCode() shouldBe 502
        response.contentType() shouldStartWith "application/problem+json"
        response.json()["code"].asString() shouldBe "soundeo_unavailable"
        soundeo.searches().isEmpty() shouldBe true
        stub.playlistUris(sourceId).size shouldBe 4
        stub.playlistUris(inSoundeoId) shouldBe listOf("spotify:track:track-existing")
        stub.playlistUris(notInSoundeoId).isEmpty() shouldBe true
        val store = getBean<SoundeoCheckStore>()
        store.findOpenRun() shouldBe null
        store.findLatestRun() shouldBe null
    }

    "resumes the open run over a half-moved track without a duplicate destination add and finishes the removal" {
        stub.reset(
            playlists = mapOf(
                sourceId to StubPlaylist(
                    id = sourceId,
                    name = "pick",
                    trackCount = 1,
                    tracks = listOf(
                        StubPlaylistTrack("track-in", "One Night (Extended Mix)", listOf("Technogen")),
                    ),
                ),
                inSoundeoId to StubPlaylist(
                    id = inSoundeoId,
                    name = "in soundeo",
                    trackCount = 1,
                    tracks = listOf(
                        StubPlaylistTrack("track-in", "One Night (Extended Mix)", listOf("Technogen")),
                    ),
                ),
                notInSoundeoId to StubPlaylist(notInSoundeoId, "not in soundeo", 0),
            ),
        )
        soundeo.reset()
        connectSpotify()
        putConfig(sourceId, inSoundeoId, notInSoundeoId).statusCode() shouldBe 200

        val store = getBean<SoundeoCheckStore>()
        val open = store.createRun()
        store.recordOutcome(
            open.id,
            SoundeoTrackOutcome(
                spotifyId = "track-in",
                name = "One Night (Extended Mix)",
                artists = listOf("Technogen"),
                outcome = SoundeoOutcome.IN_SOUNDEO,
                soundeoUrl = "https://soundeo.example/track/111.html",
                reason = null,
                addedToDestination = true,
                removedFromSource = false,
            ),
        )
        store.releaseClaim(open.id)

        val response = postRun()

        response.statusCode() shouldBe 200
        val body = response.json()
        body["id"].asInt() shouldBe open.id
        body["status"].asString() shouldBe "complete"
        body["counts"]["inSoundeo"].asInt() shouldBe 1
        stub.playlistUris(inSoundeoId) shouldBe listOf("spotify:track:track-in")
        stub.playlistUris(sourceId).isEmpty() shouldBe true
        soundeo.searches().isEmpty() shouldBe true
        val outcome = store.getRunOutcomes(open.id).single()
        outcome.addedToDestination shouldBe true
        outcome.removedFromSource shouldBe true
    }

    "rerunning after an unresolved track retries it while it remains in the source" {
        stub.reset(playlists = unresolvedPlaylists())
        soundeo.reset(
            rowsByQuery = mapOf("Missing Song Other Artist" to emptyList()),
            unparseableQueries = setOf("Broken Lookup Broken Artist"),
        )
        connectSpotify()
        putConfig(sourceId, inSoundeoId, notInSoundeoId).statusCode() shouldBe 200

        val first = postRun()

        first.statusCode() shouldBe 200
        val firstId = first.json()["id"].asInt()
        first.json()["counts"]["unresolved"].asInt() shouldBe 1
        stub.playlistUris(sourceId) shouldBe listOf("spotify:track:track-unresolved")

        soundeo.reset(
            rowsByQuery = mapOf(
                "Broken Lookup Broken Artist" to listOf(
                    StubSoundeoRow("Broken Artist", "Broken Lookup (Original Mix)", "/track/333.html"),
                ),
            ),
        )
        val rerun = postRun()

        rerun.statusCode() shouldBe 200
        val body = rerun.json()
        body["id"].asInt() shouldNotBe firstId
        body["status"].asString() shouldBe "complete"
        body["counts"]["inSoundeo"].asInt() shouldBe 1
        body["counts"]["unresolved"].asInt() shouldBe 0
        stub.playlistUris(sourceId).isEmpty() shouldBe true
        stub.playlistUris(inSoundeoId) shouldBe listOf("spotify:track:track-unresolved")
    }

    "returns the reconnect-prompting unauthenticated failure when the Spotify login is rejected during a run" {
        stub.reset(playlists = happyPathPlaylists(), rejectRefreshToken = true)
        soundeo.reset(
            rowsByQuery = mapOf(
                "One Night Technogen" to listOf(
                    StubSoundeoRow("Technogen", "One Night (Original Mix)", "/track/111.html"),
                ),
            ),
        )
        stub.addFault(ErrorFault(StubOperation.PLAYLIST_READ, label = "pick", status = 401))
        connectSpotify()
        putConfig(sourceId, inSoundeoId, notInSoundeoId).statusCode() shouldBe 200

        val response = postRun()

        response.statusCode() shouldBe 401
        response.json()["code"].asString() shouldBe "unauthenticated"
        stub.playlistUris(sourceId).size shouldBe 4
        stub.playlistUris(inSoundeoId) shouldBe listOf("spotify:track:track-existing")
        get("/auth/spotify/status").json()["connected"].asBoolean() shouldBe false
    }

    "returns the reconnect-prompting scope failure when Spotify rejects a destination add during a run" {
        stub.reset(playlists = happyPathPlaylists())
        soundeo.reset(
            rowsByQuery = mapOf(
                "One Night Technogen" to listOf(
                    StubSoundeoRow("Technogen", "One Night (Original Mix)", "/track/111.html"),
                ),
            ),
        )
        stub.addFault(ErrorFault(StubOperation.PLAYLIST_ADD, label = "in soundeo", status = 403))
        connectSpotify()
        putConfig(sourceId, inSoundeoId, notInSoundeoId).statusCode() shouldBe 200

        val response = postRun()

        response.statusCode() shouldBe 403
        response.json()["code"].asString() shouldBe "insufficient_scope"
        stub.playlistUris(sourceId).size shouldBe 4
        stub.playlistUris(inSoundeoId) shouldBe listOf("spotify:track:track-existing")
    }
})

private fun happyPathPlaylists(): Map<String, StubPlaylist> = mapOf(
    "4pX2kL9sQe7mN1vT8wYb3C" to StubPlaylist(
        id = "4pX2kL9sQe7mN1vT8wYb3C",
        name = "pick",
        trackCount = 5,
        tracks = listOf(
            StubPlaylistTrack("track-in", "One Night (Extended Mix)", listOf("Technogen")),
            StubPlaylistTrack("track-in", "One Night (Extended Mix)", listOf("Technogen")),
            StubPlaylistTrack("track-out", "Missing Song", listOf("Other Artist")),
            StubPlaylistTrack("track-existing", "Already There", listOf("Existing Artist")),
        ),
    ),
    "7rB5nM3dF6hJ2kP9xQwZ4e" to StubPlaylist(
        id = "7rB5nM3dF6hJ2kP9xQwZ4e",
        name = "in soundeo",
        trackCount = 1,
        tracks = listOf(StubPlaylistTrack("track-existing", "Already There", listOf("Existing Artist"))),
    ),
    "2sW8cV4gT1yH6uJ3zXaN7m" to StubPlaylist(
        id = "2sW8cV4gT1yH6uJ3zXaN7m",
        name = "not in soundeo",
        trackCount = 0,
    ),
)

private fun unresolvedPlaylists(): Map<String, StubPlaylist> = mapOf(
    "4pX2kL9sQe7mN1vT8wYb3C" to StubPlaylist(
        id = "4pX2kL9sQe7mN1vT8wYb3C",
        name = "pick",
        trackCount = 2,
        tracks = listOf(
            StubPlaylistTrack("track-unresolved", "Broken Lookup", listOf("Broken Artist")),
            StubPlaylistTrack("track-out", "Missing Song", listOf("Other Artist")),
        ),
    ),
    "7rB5nM3dF6hJ2kP9xQwZ4e" to StubPlaylist("7rB5nM3dF6hJ2kP9xQwZ4e", "in soundeo", 0),
    "2sW8cV4gT1yH6uJ3zXaN7m" to StubPlaylist("2sW8cV4gT1yH6uJ3zXaN7m", "not in soundeo", 0),
)

private fun baseUrl(): String = "http://localhost:${System.getProperty("server.port")}"

private fun postRun(): HttpResponse<String> = HttpClient.newHttpClient().send(
    HttpRequest.newBuilder(URI.create("${baseUrl()}/soundeo/run"))
        .POST(HttpRequest.BodyPublishers.noBody())
        .build(),
    HttpResponse.BodyHandlers.ofString(),
)

private fun get(path: String): HttpResponse<String> = HttpClient.newHttpClient().send(
    HttpRequest.newBuilder(URI.create("${baseUrl()}$path")).GET().build(),
    HttpResponse.BodyHandlers.ofString(),
)

private fun putConfig(
    sourcePlaylistId: String,
    inSoundeoPlaylistId: String,
    notInSoundeoPlaylistId: String,
): HttpResponse<String> = HttpClient.newHttpClient().send(
    HttpRequest.newBuilder(URI.create("${baseUrl()}/soundeo/config"))
        .header("Content-Type", "application/json")
        .PUT(
            HttpRequest.BodyPublishers.ofString(
                """
                {
                  "sourcePlaylistId": "$sourcePlaylistId",
                  "inSoundeoPlaylistId": "$inSoundeoPlaylistId",
                  "notInSoundeoPlaylistId": "$notInSoundeoPlaylistId"
                }
                """.trimIndent(),
            ),
        )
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
