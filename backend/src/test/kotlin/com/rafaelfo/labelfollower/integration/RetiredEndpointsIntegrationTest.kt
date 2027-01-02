package com.rafaelfo.labelfollower.integration

import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets

private const val RETIRED_ISRC = "USRET2600001"
private const val RETIRED_TRACK_ID = "trackretired260000001"

@Tags("integration")
@IntegrationTest
class RetiredEndpointsIntegrationTest : StringSpec({

    val stub = SpotifyStubExtension.stub

    "the retired track and introspect endpoints return 404 while the follow resolve still finds the track" {
        stub.reset(
            mapOf(
                "Monstercat" to listOf(
                    StubAlbum(
                        id = "album-retired-1",
                        name = "Retired Release",
                        releaseDate = "2026-12-01",
                        tracks = listOf(
                            StubTrack(
                                id = RETIRED_TRACK_ID,
                                name = "Retired Track",
                                isrc = RETIRED_ISRC,
                            ),
                        ),
                    ),
                ),
            ),
        )
        val port = System.getProperty("server.port")
        val client = HttpClient.newHttpClient()

        val resolved = client.send(
            HttpRequest.newBuilder(
                URI.create(
                    "http://localhost:$port/label/resolve?input=" +
                        URLEncoder.encode(RETIRED_ISRC, StandardCharsets.UTF_8),
                ),
            ).GET().build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        resolved.statusCode() shouldBe 200
        resolved.body() shouldContain RETIRED_ISRC

        val requests = listOf(
            HttpRequest.newBuilder(URI.create("http://localhost:$port/track/$RETIRED_ISRC"))
                .GET()
                .build(),
            HttpRequest.newBuilder(URI.create("http://localhost:$port/introspect/fromTrack/$RETIRED_ISRC"))
                .GET()
                .build(),
            HttpRequest.newBuilder(URI.create("http://localhost:$port/introspect/newTracks/$RETIRED_ISRC"))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(),
        )

        for (request in requests) {
            val response = client.send(request, HttpResponse.BodyHandlers.ofString())

            response.statusCode() shouldBe 404
            response.body() shouldContain """"code":"resource_not_found""""
        }
    }
})
