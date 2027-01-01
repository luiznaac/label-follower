package com.rafaelfo.labelfollower.integration

import com.rafaelfo.labelfollower.integrations.database.SpotifyAccountStore
import com.rafaelfo.labelfollower.integrations.database.StoredSpotifyAccount
import com.rafaelfo.labelfollower.integrations.httputils.sharedJsonMapper
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import tools.jackson.databind.JsonNode
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

@Tags("integration")
@IntegrationTest
class SoundeoConfigIntegrationTest : StringSpec({

    val stub = SpotifyStubExtension.stub
    val sourceId = "4pX2kL9sQe7mN1vT8wYb3C"
    val inId = "7rB5nM3dF6hJ2kP9xQwZ4e"
    val notInId = "2sW8cV4gT1yH6uJ3zXaN7m"

    beforeEach {
        stub.reset(emptyMap())
        stub.registerPlaylist(sourceId, "pick", 132)
        stub.registerPlaylist(inId, "in soundeo", 57)
        stub.registerPlaylist(notInId, "not in soundeo", 75)
    }

    "returns 401 unauthenticated on every soundeo endpoint before Spotify is connected" {
        val config = get("/soundeo/config")
        config.statusCode() shouldBe 401
        config.json()["code"].asString() shouldBe "unauthenticated"

        val lookup = get("/soundeo/playlist/$sourceId")
        lookup.statusCode() shouldBe 401
        lookup.json()["code"].asString() shouldBe "unauthenticated"

        val save = putConfig(sourceId, inId, notInId)
        save.statusCode() shouldBe 401
        save.json()["code"].asString() shouldBe "unauthenticated"
    }

    "reports the read-scope grant in auth status and rejects config with insufficient_scope when missing" {
        connectSpotify()
        val status = get("/auth/spotify/status").json()
        status["connected"].asBoolean() shouldBe true
        status["hasPlaylistReadScopes"].asBoolean() shouldBe true

        getBean<SpotifyAccountStore>().replace(
            StoredSpotifyAccount(
                spotifyUserId = "spotify-user-1",
                refreshToken = "stub-refresh-token",
                scopes = "playlist-modify-public playlist-modify-private",
            ),
        )

        val missingStatus = get("/auth/spotify/status").json()
        missingStatus["connected"].asBoolean() shouldBe true
        missingStatus["hasPlaylistReadScopes"].asBoolean() shouldBe false

        val config = get("/soundeo/config")
        config.statusCode() shouldBe 403
        config.contentType() shouldStartWith "application/problem+json"
        val problem = config.json()
        problem["title"].asString() shouldBe "Insufficient Scope"
        problem["code"].asString() shouldBe "insufficient_scope"
        problem["detail"].asString() shouldBe
            "The Spotify authorization is missing the required playlist read scopes."
    }

    "returns the unconfigured shape with no defaults after connecting" {
        connectSpotify()

        val response = get("/soundeo/config")

        response.statusCode() shouldBe 200
        val body = response.json()
        body["configured"].asBoolean() shouldBe false
        body.get("source").isNull shouldBe true
        body.get("inSoundeo").isNull shouldBe true
        body.get("notInSoundeo").isNull shouldBe true
    }

    "resolves a live playlist lookup and maps unknown and malformed ids to bounded failures" {
        connectSpotify()

        val found = get("/soundeo/playlist/$sourceId")
        found.statusCode() shouldBe 200
        val playlist = found.json()
        playlist["id"].asString() shouldBe sourceId
        playlist["name"].asString() shouldBe "pick"
        playlist["trackCount"].asInt() shouldBe 132

        val unknown = get("/soundeo/playlist/9kW4pR6tY2bN7mX3vC8hJ5")
        unknown.statusCode() shouldBe 404
        unknown.json()["code"].asString() shouldBe "resource_not_found"

        val malformed = get("/soundeo/playlist/not-an-id")
        malformed.statusCode() shouldBe 400
        malformed.json()["code"].asString() shouldBe "invalid_argument"
    }

    "validates distinct resolving playlists, persists them and returns live refs on reload" {
        connectSpotify()

        val duplicate = putConfig(sourceId, sourceId, notInId)
        duplicate.statusCode() shouldBe 400
        duplicate.json()["code"].asString() shouldBe "invalid_argument"
        duplicate.json()["detail"].asString() shouldBe
            "The request contains an invalid argument. Invalid field: inSoundeoPlaylistId."

        val malformed = putConfig("bad-id", inId, notInId)
        malformed.statusCode() shouldBe 400
        malformed.json()["detail"].asString() shouldBe
            "The request contains an invalid argument. Invalid field: sourcePlaylistId."

        val notFound = putConfig(sourceId, inId, "9kW4pR6tY2bN7mX3vC8hJ5")
        notFound.statusCode() shouldBe 400
        notFound.json()["detail"].asString() shouldBe
            "The request contains an invalid argument. Invalid field: notInSoundeoPlaylistId."
        get("/soundeo/config").json()["configured"].asBoolean() shouldBe false

        val saved = putConfig(sourceId, inId, notInId)
        saved.statusCode() shouldBe 200
        val savedBody = saved.json()
        savedBody["configured"].asBoolean() shouldBe true
        savedBody["source"]["name"].asString() shouldBe "pick"
        savedBody["source"]["trackCount"].asInt() shouldBe 132
        savedBody["inSoundeo"]["name"].asString() shouldBe "in soundeo"
        savedBody["notInSoundeo"]["name"].asString() shouldBe "not in soundeo"

        val reloaded = get("/soundeo/config")
        reloaded.statusCode() shouldBe 200
        val config = reloaded.json()
        config["configured"].asBoolean() shouldBe true
        config["source"]["id"].asString() shouldBe sourceId
        config["source"]["name"].asString() shouldBe "pick"
        config["inSoundeo"]["trackCount"].asInt() shouldBe 57
        config["notInSoundeo"]["trackCount"].asInt() shouldBe 75
    }

    "keeps a stored playlist id with null name and count when its live lookup fails" {
        connectSpotify()
        putConfig(sourceId, inId, notInId).statusCode() shouldBe 200
        stub.reset(emptyMap())

        val response = get("/soundeo/config")

        response.statusCode() shouldBe 200
        val body = response.json()
        body["configured"].asBoolean() shouldBe true
        body["source"]["id"].asString() shouldBe sourceId
        body["source"]["name"].isNull shouldBe true
        body["source"]["trackCount"].isNull shouldBe true
        body["inSoundeo"]["id"].asString() shouldBe inId
        body["inSoundeo"]["name"].isNull shouldBe true
        body["notInSoundeo"]["id"].asString() shouldBe notInId
        body["notInSoundeo"]["name"].isNull shouldBe true
    }
})

private fun baseUrl(): String = "http://localhost:${System.getProperty("server.port")}"

private fun get(path: String): HttpResponse<String> = HttpClient.newHttpClient().send(
    HttpRequest.newBuilder(URI.create("${baseUrl()}$path"))
        .GET()
        .build(),
    HttpResponse.BodyHandlers.ofString(),
)

private fun putConfig(
    source: String,
    inSoundeo: String,
    notInSoundeo: String,
): HttpResponse<String> = HttpClient.newHttpClient().send(
    HttpRequest.newBuilder(URI.create("${baseUrl()}/soundeo/config"))
        .header("Content-Type", "application/json")
        .PUT(
            HttpRequest.BodyPublishers.ofString(
                """{"sourcePlaylistId":"$source","inSoundeoPlaylistId":"$inSoundeo",""" +
                    """"notInSoundeoPlaylistId":"$notInSoundeo"}""",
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
