package com.rafaelfo.labelfollower.integrations.spotify

import com.rafaelfo.labelfollower.integrations.httputils.toJson
import com.rafaelfo.labelfollower.usecases.error.UnauthenticatedException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import okhttp3.Response
import okhttp3.ResponseBody
import java.time.Clock
import java.time.Instant.now
import java.util.Base64

class SpotifyAuthTest : StringSpec({

    val spotifyConfig = spotifyConfig()
    val spotifyHttpClient = mockk<SpotifyHttpClient>()
    val clock = mockk<Clock>().also {
        every { it.instant() } returns now()
    }
    var auth = SpotifyAuth(spotifyConfig, spotifyHttpClient, clock)

    beforeEach {
        clearMocks(spotifyHttpClient)
        auth = SpotifyAuth(spotifyConfig, spotifyHttpClient, clock)
    }

    "should correctly get token" {
        val expectedToken = "THIS_IS_MY_TOKEN"
        val response = mockResponse(authResponse(expectedToken).toJson())
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns response

        auth.getToken() shouldBe expectedToken
        verify(exactly = 1) {
            spotifyHttpClient.post(
                url = spotifyConfig.authUri,
                formBody = mapOf("grant_type" to "client_credentials"),
                headers = mapOf(
                    "Content-Type" to "application/x-www-form-urlencoded",
                    "Authorization" to buildAuthHeader(spotifyConfig.clientId, spotifyConfig.clientSecret),
                ),
                tokenRequest = true,
            )
        }
    }

    "should not get token if token is already set" {
        val expectedToken = "THIS_IS_MY_TOKEN_2"
        val response = mockResponse(authResponse(expectedToken).toJson())
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns response

        auth.getToken() shouldBe expectedToken
        auth.getToken() shouldBe expectedToken

        verify(exactly = 1) {
            spotifyHttpClient.post(
                url = spotifyConfig.authUri,
                formBody = mapOf("grant_type" to "client_credentials"),
                headers = mapOf(
                    "Content-Type" to "application/x-www-form-urlencoded",
                    "Authorization" to buildAuthHeader(spotifyConfig.clientId, spotifyConfig.clientSecret),
                ),
                tokenRequest = true,
            )
        }
    }

    "should get new token if token is expired" {
        val expectedToken1 = "THIS_IS_MY_TOKEN_1"
        val expectedToken2 = "THIS_IS_MY_TOKEN_2"
        val response = mockResponse(
            authResponse(expectedToken1).toJson(),
            authResponse(expectedToken2).toJson(),
        )
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns response

        auth.getToken() shouldBe expectedToken1

        every { clock.instant() } returns now().plusSeconds(3601)
        auth.getToken() shouldBe expectedToken2

        verify(exactly = 2) {
            spotifyHttpClient.post(
                url = spotifyConfig.authUri,
                formBody = mapOf("grant_type" to "client_credentials"),
                headers = mapOf(
                    "Content-Type" to "application/x-www-form-urlencoded",
                    "Authorization" to buildAuthHeader(spotifyConfig.clientId, spotifyConfig.clientSecret),
                ),
                tokenRequest = true,
            )
        }
    }

    "retries a data call once after refreshing on a 401" {
        val response = mockResponse(
            authResponse("token-1").toJson(),
            authResponse("token-2").toJson(),
        )
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns response

        val result = auth.withToken { token ->
            if (token == "token-1") throw UnauthenticatedException()
            "ok-$token"
        }

        result shouldBe "ok-token-2"
        verify(exactly = 2) { spotifyHttpClient.post(any(), any(), any(), any(), any()) }
    }

    "surfaces unauthenticated when the retried data call still returns 401" {
        val response = mockResponse(
            authResponse("token-1").toJson(),
            authResponse("token-2").toJson(),
        )
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns response

        shouldThrow<UnauthenticatedException> {
            auth.withToken { throw UnauthenticatedException() }
        }

        verify(exactly = 2) { spotifyHttpClient.post(any(), any(), any(), any(), any()) }
    }
})

private fun mockResponse(vararg json: String): Response {
    val body = mockk<ResponseBody>()
    if (json.size == 1) {
        every { body.string() } returns json.single()
    } else {
        every { body.string() } returnsMany json.toList()
    }
    val response = mockk<Response>()
    every { response.isSuccessful } returns true
    every { response.body } returns body
    return response
}

private fun authResponse(expectedToken: String) = AuthResponseForTest(
    access_token = expectedToken,
    token_type = "AA",
    expires_in = "3600",
)

private data class AuthResponseForTest(
    val access_token: String,
    val token_type: String,
    val expires_in: String,
)

private fun buildAuthHeader(clientId: String, clientSecret: String): String {
    val param = Base64.getEncoder().encodeToString(
        "$clientId:$clientSecret".toByteArray()
    )

    return "Basic $param"
}

private fun spotifyConfig() = SpotifyConfig(
    clientId = "CLIENT_ID",
    clientSecret = "SECRET!!!",
    authUri = "http://this.is.an.uri/auth/",
    apiUri = "http://this.is.an.uri/api/",
)
