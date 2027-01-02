package com.rafaelfo.labelfollower.integration

import com.rafaelfo.labelfollower.integrations.httputils.sharedJsonMapper
import com.rafaelfo.labelfollower.models.SoundeoConfig
import com.rafaelfo.labelfollower.usecases.SoundeoCheckStore
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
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
})

private fun baseUrl(): String = "http://localhost:${System.getProperty("server.port")}"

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
