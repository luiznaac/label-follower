package com.rafaelfo.labelfollower.integrations.spotify

import com.rafaelfo.labelfollower.integrations.httputils.parsedBody
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Clock
import java.util.Base64

@Component
class SpotifyAuth(
    private val spotifyConfig: SpotifyConfig,
    private val spotifyHttpClient: SpotifyHttpClient,
    private val clock: Clock,
) {

    private val log = LoggerFactory.getLogger(SpotifyAuth::class.java)
    private val tokenCache = SingleFlightTokenCache(clock, log)

    fun getToken(): String = tokenCache.getToken { requestNewToken() }

    fun <T> withToken(call: (String) -> T): T = withForcedRefreshOnUnauthorized(
        token = ::getToken,
        refresh = { failedToken -> tokenCache.refreshToken(failedToken) { requestNewToken() } },
        call = call,
    )

    private fun requestNewToken(): TokenGrant {
        val response = spotifyHttpClient.post(
            url = spotifyConfig.authUri,
            formBody = mapOf("grant_type" to "client_credentials"),
            headers = mapOf(
                "Content-Type" to "application/x-www-form-urlencoded",
                "Authorization" to spotifyConfig.buildAuthorizationHeader(),
            ),
            tokenRequest = true,
        )

        val auth = response.parsedBody<AuthResponse>()
        return TokenGrant(auth.access_token, auth.expires_in.toLong())
    }
}

private data class AuthResponse(
    val access_token: String,
    val token_type: String,
    val expires_in: String,
)

fun SpotifyConfig.buildAuthorizationHeader(): String {
    val param = Base64.getEncoder().encodeToString(
        "$clientId:$clientSecret".toByteArray()
    )

    return "Basic $param"
}
