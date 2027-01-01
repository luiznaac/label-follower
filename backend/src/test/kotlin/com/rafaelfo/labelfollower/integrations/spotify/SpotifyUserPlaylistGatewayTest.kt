package com.rafaelfo.labelfollower.integrations.spotify

import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.Track
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import okhttp3.Response
import okhttp3.ResponseBody

class SpotifyUserPlaylistGatewayTest : StringSpec({

    val spotifyConfig = SpotifyConfig(
        clientId = "CLIENT_ID",
        clientSecret = "SECRET!!!",
        authUri = "http://auth.example/api/token/",
        apiUri = "http://api.example",
    )
    val spotifyUserAuth = mockk<SpotifyUserAuth>()
    val spotifyHttpClient = mockk<SpotifyHttpClient>()
    val gateway = SpotifyUserPlaylistGateway(spotifyConfig, spotifyUserAuth, spotifyHttpClient)

    "resolves the Spotify account and token inside the integration layer" {
        every { spotifyUserAuth.getSpotifyUserId() } returns "spotify-user-1"
        every { spotifyUserAuth.withFreshAccessToken<Any?>(any()) } answers {
            firstArg<Function1<String, Any?>>().invoke("user-token")
        }
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns
            jsonResponse("""{"id":"playlist-1"}""")

        gateway.createPlaylistWith(
            label = Label(name = "Monstercat", copyrights = setOf("℗ 2026 Monstercat")),
            tracks = setOf(Track(name = "Surface", isrc = "CA5KR2600001", spotifyId = "track-1")),
        )

        verify {
            spotifyHttpClient.post(
                url = "http://api.example/v1/users/spotify-user-1/playlists",
                formBody = emptyMap(),
                body = any(),
                headers = mapOf("Authorization" to "Bearer user-token"),
                tokenRequest = false,
            )
        }
        val uris = slot<Map<String, Any?>>()
        verify {
            spotifyHttpClient.post(
                url = "http://api.example/v1/playlists/playlist-1/tracks",
                formBody = emptyMap(),
                body = capture(uris),
                headers = mapOf("Authorization" to "Bearer user-token"),
                tokenRequest = false,
            )
        }
        uris.captured["uris"] shouldBe listOf("spotify:track:track-1")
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
