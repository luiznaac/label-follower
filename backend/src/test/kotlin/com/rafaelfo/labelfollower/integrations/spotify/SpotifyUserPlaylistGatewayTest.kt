package com.rafaelfo.labelfollower.integrations.spotify

import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.PlaylistRef
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.usecases.error.PermissionDeniedException
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import com.rafaelfo.labelfollower.usecases.error.UpstreamInvalidPayloadException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import okhttp3.Response
import okhttp3.ResponseBody
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class SpotifyUserPlaylistGatewayTest : StringSpec({

    val spotifyConfig = SpotifyConfig(
        clientId = "CLIENT_ID",
        clientSecret = "SECRET!!!",
        authUri = "http://auth.example/api/token/",
        apiUri = "http://api.example",
    )
    val spotifyUserAuth = mockk<SpotifyUserAuth>()
    val spotifyHttpClient = mockk<SpotifyHttpClient>()
    val clock = Clock.fixed(Instant.parse("2027-01-01T12:00:00Z"), ZoneOffset.UTC)
    val gateway = SpotifyUserPlaylistGateway(spotifyConfig, spotifyUserAuth, spotifyHttpClient, clock)

    "resolves the Spotify account and token inside the integration layer" {
        every { spotifyUserAuth.withFreshAccessToken<Any?>(any()) } answers {
            firstArg<Function1<String, Any?>>().invoke("user-token")
        }
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns
            jsonResponse("""{"id":"playlist-1"}""")

        val playlistId = gateway.createPlaylist(
            label = Label.seed("Monstercat", copyrights = setOf("℗ 2026 Monstercat")),
        )
        gateway.addTracks(
            playlistId = playlistId,
            tracks = setOf(Track(name = "Surface", isrc = "CA5KR2600001", spotifyId = "track-1")),
        )

        verify {
            spotifyHttpClient.post(
                url = "http://api.example/v1/me/playlists",
                formBody = emptyMap(),
                body = mapOf("name" to "2027-01-01T12:00:00Z-Monstercat"),
                headers = mapOf("Authorization" to "Bearer user-token"),
                tokenRequest = false,
            )
        }
        val uris = slot<Map<String, Any?>>()
        verify {
            spotifyHttpClient.post(
                url = "http://api.example/v1/playlists/playlist-1/items",
                formBody = emptyMap(),
                body = capture(uris),
                headers = mapOf("Authorization" to "Bearer user-token"),
                tokenRequest = false,
            )
        }
        uris.captured["uris"] shouldBe listOf("spotify:track:track-1")
    }
    "resolves a playlist to its live name and track count through the connected account" {
        every { spotifyUserAuth.withFreshAccessToken<Any?>(any()) } answers {
            firstArg<Function1<String, Any?>>().invoke("user-token")
        }
        every { spotifyHttpClient.get(any(), any(), any(), any(), any(), any()) } returns
            jsonResponse("""{"id":"4pX2kL9sQe7mN1vT8wYb3C","name":"pick","tracks":{"total":132}}""")

        val playlist = gateway.findPlaylist("4pX2kL9sQe7mN1vT8wYb3C")

        playlist shouldBe PlaylistRef(
            id = "4pX2kL9sQe7mN1vT8wYb3C",
            name = "pick",
            trackCount = 132,
        )
        verify {
            spotifyHttpClient.get(
                url = "http://api.example",
                path = "v1/playlists/4pX2kL9sQe7mN1vT8wYb3C",
                headers = mapOf("Authorization" to "Bearer user-token"),
                queryParameters = emptyMap(),
                notFoundIsResourceNotFound = true,
            )
        }
    }

    "maps a forbidden playlist lookup to resource not found" {
        every { spotifyUserAuth.withFreshAccessToken<Any?>(any()) } throws
            PermissionDeniedException()

        shouldThrow<ResourceNotFoundException> {
            gateway.findPlaylist("4pX2kL9sQe7mN1vT8wYb3C")
        }
    }

    "rejects a malformed playlist payload without a name or track total" {
        every { spotifyUserAuth.withFreshAccessToken<Any?>(any()) } answers {
            firstArg<Function1<String, Any?>>().invoke("user-token")
        }
        every { spotifyHttpClient.get(any(), any(), any(), any(), any(), any()) } returns
            jsonResponse("""{"id":"4pX2kL9sQe7mN1vT8wYb3C","tracks":{}}""")

        shouldThrow<UpstreamInvalidPayloadException> {
            gateway.findPlaylist("4pX2kL9sQe7mN1vT8wYb3C")
        }
    }
})

private fun jsonResponse(json: String): Response {
    val body = mockk<ResponseBody>()
    every { body.string() } returns json
    val response = mockk<Response>()
    every { response.isSuccessful } returns true
    every { response.body } returns body
    return response
}
