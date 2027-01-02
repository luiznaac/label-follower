package com.rafaelfo.labelfollower.integration

import com.rafaelfo.labelfollower.integrations.database.LabelAliasTable
import com.rafaelfo.labelfollower.integrations.database.LabelArtistTable
import com.rafaelfo.labelfollower.integrations.database.LabelCopyrightTable
import com.rafaelfo.labelfollower.integrations.database.LabelOwnerTable
import com.rafaelfo.labelfollower.integrations.database.LabelTable
import com.rafaelfo.labelfollower.integrations.database.LabelTrackTable
import com.rafaelfo.labelfollower.integrations.database.TrackTable
import com.rafaelfo.labelfollower.integrations.httputils.sharedJsonMapper
import com.rafaelfo.labelfollower.models.Album
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.ReleaseDate
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.usecases.OurInfoGateway
import com.rafaelfo.labelfollower.usecases.TrackRecorder
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import tools.jackson.databind.JsonNode
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets

private const val FOLLOW_ISRC = "CAFOL2600001"
private const val FOLLOW_TRACK_ID = "trackfollow23000000001"
private const val FOLLOW_LINK = "https://open.spotify.com/intl-pt/track/$FOLLOW_TRACK_ID?si=share"
private const val FOLLOW_URI = "spotify:track:$FOLLOW_TRACK_ID"

@Tags("integration")
@IntegrationTest
class FollowIntegrationTest : StringSpec({

    val stub = SpotifyStubExtension.stub

    "resolve is read-only, follow persists the signature only, re-follow is idempotent and the list reports it" {
        stub.reset(mapOf("Monstercat" to listOf(followAlbum())))
        val gateway = getBean<OurInfoGateway>()

        val resolved = getResolve(FOLLOW_ISRC)

        resolved.statusCode() shouldBe 200
        val resolution = resolved.json()
        resolution["followed"].asBoolean() shouldBe false
        val track = resolution["track"]
        track["isrc"].asString() shouldBe FOLLOW_ISRC
        track["name"].asString() shouldBe "Follow Track One"
        track["spotifyId"].asString() shouldBe FOLLOW_TRACK_ID
        track["artists"].values().map { it.asString() } shouldBe listOf("Fixture Artist")
        val signature = resolution["label"]
        signature["displayName"].asString() shouldBe "Monstercat"
        signature["aliases"].values().map { it.asString() } shouldBe listOf("Monstercat")
        signature["ownerKeys"].values().map { it.asString() } shouldBe listOf("monstercat")
        signature["artists"].values().map { it.asString() } shouldBe listOf("artist-fixture")
        gateway.getLabels() shouldBe emptySet()
        gateway.knownTrackIsrcs("monstercat") shouldBe emptySet()
        stub.createdPlaylistIds() shouldBe emptyList()

        val resolvedByLink = getResolve(FOLLOW_LINK)

        resolvedByLink.statusCode() shouldBe 200
        resolvedByLink.json() shouldBe resolution

        val followed = postFollow(FOLLOW_URI)

        followed.statusCode() shouldBe 200
        val followedBody = followed.json()
        followedBody["displayName"].asString() shouldBe "Monstercat"
        followedBody["aliases"].values().map { it.asString() } shouldBe listOf("Monstercat")
        followedBody["ownerKeys"].values().map { it.asString() } shouldBe listOf("monstercat")
        followedBody["artists"].values().map { it.asString() } shouldBe listOf("artist-fixture")
        followedBody["recordedTrackCount"].asInt() shouldBe 0
        gateway.getLabelBy("Monstercat") shouldBe expectedFollowedLabel()
        gateway.knownTrackIsrcs("monstercat") shouldBe emptySet()
        gateway.recordedTrackCount("monstercat") shouldBe 0
        stub.createdPlaylistIds() shouldBe emptyList()
        assertFollowStoredSignatureOnly()
        getResolve(FOLLOW_ISRC).json()["followed"].asBoolean() shouldBe true
        getResolve(FOLLOW_URI).json()["followed"].asBoolean() shouldBe true

        val refollowed = postFollow(FOLLOW_ISRC)

        refollowed.statusCode() shouldBe 200
        refollowed.json() shouldBe followedBody
        gateway.getLabels() shouldBe setOf(expectedFollowedLabel())
        assertFollowStoredSignatureOnly()

        val followedList = getFollowed()

        followedList.statusCode() shouldBe 200
        val listBody = followedList.json()
        listBody.size() shouldBe 1
        listBody[0] shouldBe followedBody
    }

    "the followed list reports each label's recorded catalog track count" {
        val recorder = getBean<TrackRecorder>()
        val monstercat = Label.seed("Monstercat")
        val tracks = setOf(
            Track(name = "One", isrc = "CA5KR2600011", spotifyId = "spotify-track-1"),
            Track(name = "Two", isrc = "CA5KR2600012", spotifyId = "spotify-track-2"),
        )
        recorder.record(
            monstercat,
            setOf(
                Album(
                    albumId = "album-count",
                    name = "Count Release",
                    releaseDate = ReleaseDate.parse("2026-12-01"),
                    albumType = "album",
                    tracks = tracks,
                    reportedLabel = "Monstercat",
                    ownerKeys = emptySet(),
                    artistIds = emptySet(),
                    artistNames = emptyList(),
                ),
            ),
        )
        recorder.record(Label.seed("NCS"), emptySet())

        val response = getFollowed()

        response.statusCode() shouldBe 200
        val body = response.json()
        body.size() shouldBe 2
        body[0]["displayName"].asString() shouldBe "Monstercat"
        body[0]["recordedTrackCount"].asInt() shouldBe 2
        body[1]["displayName"].asString() shouldBe "NCS"
        body[1]["recordedTrackCount"].asInt() shouldBe 0
    }

    "malformed input is rejected with 400 invalid_argument on resolve and follow without calling Spotify" {
        stub.reset(mapOf("Monstercat" to listOf(followAlbum())))

        val resolved = getResolve("not-a-track")
        val followed = postFollow("https://open.spotify.com/album/$FOLLOW_TRACK_ID")

        for ((response, path) in listOf(resolved to "/label/resolve", followed to "/label/follow")) {
            response.statusCode() shouldBe 400
            response.contentType() shouldStartWith "application/problem+json"
            val problem = response.json()
            problem["type"].asString() shouldBe "about:blank"
            problem["title"].asString() shouldBe "Invalid Argument"
            problem["status"].asInt() shouldBe 400
            problem["detail"].asString() shouldBe "The request contains an invalid argument."
            problem["instance"].asString() shouldBe path
            problem["code"].asString() shouldBe "invalid_argument"
        }
        stub.requestCount() shouldBe 0
        getBean<OurInfoGateway>().getLabels() shouldBe emptySet()
    }

    "unknown ISRC and unknown Spotify track ids map to 404 resource_not_found" {
        stub.reset(mapOf("Monstercat" to listOf(followAlbum())))

        val responses = listOf(
            getResolve("USXXX9900001"),
            getResolve("spotify:track:missingtrack1"),
            postFollow("USXXX9900001"),
        )

        for (response in responses) {
            response.statusCode() shouldBe 404
            response.contentType() shouldStartWith "application/problem+json"
            val problem = response.json()
            problem["type"].asString() shouldBe "about:blank"
            problem["title"].asString() shouldBe "Resource Not Found"
            problem["status"].asInt() shouldBe 404
            problem["detail"].asString() shouldBe "The requested resource was not found."
            problem["code"].asString() shouldBe "resource_not_found"
        }
        getBean<OurInfoGateway>().getLabels() shouldBe emptySet()
    }

    "an upstream lookup failure keeps the bounded 502 upstream_error code" {
        stub.reset(mapOf("Monstercat" to listOf(followAlbum())))
        repeat(3) { stub.addFault(ErrorFault(StubOperation.TRACK_LOOKUP, status = 500)) }

        val response = getResolve(FOLLOW_ISRC)

        response.statusCode() shouldBe 502
        response.contentType() shouldStartWith "application/problem+json"
        val problem = response.json()
        problem["title"].asString() shouldBe "Upstream Error"
        problem["status"].asInt() shouldBe 502
        problem["detail"].asString() shouldBe "The upstream service failed to respond."
        problem["instance"].asString() shouldBe "/label/resolve"
        problem["code"].asString() shouldBe "upstream_error"
    }
})

private fun expectedFollowedLabel(): Label = Label.seed(
    reportedLabel = "Monstercat",
    copyrights = setOf("2026 Monstercat"),
    ownerKeys = setOf("monstercat"),
    artistIds = setOf("artist-fixture"),
)

private fun followAlbum() = StubAlbum(
    id = "album-follow-1",
    name = "Follow Release",
    releaseDate = "2026-12-01",
    tracks = listOf(
        StubTrack(id = FOLLOW_TRACK_ID, name = "Follow Track One", isrc = FOLLOW_ISRC),
    ),
)

private fun assertFollowStoredSignatureOnly() {
    transaction {
        LabelTable.selectAll().count() shouldBe 1
        LabelAliasTable.selectAll().count() shouldBe 1
        LabelOwnerTable.selectAll().count() shouldBe 1
        LabelArtistTable.selectAll().count() shouldBe 1
        LabelCopyrightTable.selectAll().count() shouldBe 1
        LabelTrackTable.selectAll().count() shouldBe 0
        TrackTable.selectAll().count() shouldBe 0
    }
}

private fun baseUrl(): String = "http://localhost:${System.getProperty("server.port")}"

private fun getResolve(input: String): HttpResponse<String> {
    val encoded = URLEncoder.encode(input, StandardCharsets.UTF_8)
    val request = HttpRequest.newBuilder(URI.create("${baseUrl()}/label/resolve?input=$encoded")).GET().build()
    return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())
}

private fun postFollow(input: String): HttpResponse<String> {
    val request = HttpRequest.newBuilder(URI.create("${baseUrl()}/label/follow"))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(sharedJsonMapper.writeValueAsString(mapOf("input" to input))))
        .build()
    return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())
}

private fun getFollowed(): HttpResponse<String> =
    HttpClient.newHttpClient().send(
        HttpRequest.newBuilder(URI.create("${baseUrl()}/label/followed")).GET().build(),
        HttpResponse.BodyHandlers.ofString(),
    )

private fun HttpResponse<String>.json(): JsonNode = sharedJsonMapper.readTree(body())

private fun HttpResponse<String>.contentType(): String =
    headers().firstValue("Content-Type").orElse("")
