package com.rafaelfo.labelfollower.integrations.spotify

import com.rafaelfo.labelfollower.integrations.database.ExposedSpotifyAccountStore
import com.rafaelfo.labelfollower.integrations.database.SpotifyAccountStore
import com.rafaelfo.labelfollower.integrations.database.StoredSpotifyAccount
import com.rafaelfo.labelfollower.integrations.httputils.parsedBody
import com.rafaelfo.labelfollower.usecases.AuthGateway
import com.rafaelfo.labelfollower.usecases.error.UnauthenticatedException
import com.rafaelfo.labelfollower.usecases.error.UpstreamInvalidPayloadException
import com.rafaelfo.labelfollower.usecases.telemetry.EventLevel
import com.rafaelfo.labelfollower.usecases.telemetry.TelemetryAttributes
import com.rafaelfo.labelfollower.usecases.telemetry.event
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Clock

// The backend's own, permanent Spotify login — separate from SpotifyAuth (client-credentials,
// used for the app's own catalogue reads). This one holds a user access/refresh token pair so
// features like /consolidate can run without a browser in the loop: connect() is called once
// (from the OAuth callback), the refresh token is persisted, and getFreshAccessToken() mints new
// access tokens from it forever after — mirrors SpotifyAuth's in-memory token cache shape.
@Component
class SpotifyUserAuth(
    private val spotifyConfig: SpotifyConfig,
    private val spotifyHttpClient: SpotifyHttpClient,
    private val clock: Clock,
    private val accountStore: SpotifyAccountStore = ExposedSpotifyAccountStore(clock),
) : AuthGateway {

    private val log = LoggerFactory.getLogger(SpotifyUserAuth::class.java)
    private val tokenCache = SingleFlightTokenCache(clock, log)

    override fun isConnected(): Boolean = accountStore.find() != null

    override fun hasPlaylistReadScopes(): Boolean {
        val granted = accountStore.find()
            ?.scopes
            ?.split(WHITESPACE)
            ?.filter(String::isNotBlank)
            ?.toSet()
            ?: return false
        return PLAYLIST_READ_SCOPES.all { it in granted }
    }

    fun getSpotifyUserId(): String =
        accountStore.find()?.spotifyUserId ?: noAccountConnected()

    override fun connect(code: String, redirectUri: String) {
        val response = requestToken(
            mapOf(
                "grant_type" to "authorization_code",
                "code" to code,
                "redirect_uri" to redirectUri,
            )
        )
        val spotifyUserId = fetchSpotifyUserId(response.access_token)
        val refreshToken = response.refresh_token
            ?: throw UpstreamInvalidPayloadException()

        accountStore.replace(
            StoredSpotifyAccount(
                spotifyUserId = spotifyUserId,
                refreshToken = refreshToken,
                scopes = response.scope.orEmpty(),
            )
        )
        tokenCache.seed(TokenGrant(response.access_token, response.expires_in.toLong()))
    }

    override fun disconnect() {
        accountStore.delete()
        tokenCache.clear()
    }

    override fun getFreshAccessToken(): String = handleTokenRejection {
        tokenCache.getToken { refreshGrant() }
    }

    fun <T> withFreshAccessToken(call: (String) -> T): T = withForcedRefreshOnUnauthorized(
        token = ::getFreshAccessToken,
        refresh = ::refreshAfterUnauthorized,
        call = call,
    )

    private fun refreshAfterUnauthorized(failedToken: String): String = handleTokenRejection {
        tokenCache.refreshToken(failedToken) { refreshGrant() }
    }

    private fun <T> handleTokenRejection(block: () -> T): T = try {
        block()
    } catch (exception: TokenEndpointRejectedException) {
        if (exception.isInvalidGrant) {
            accountStore.delete()
            tokenCache.clear()
            log.event(
                TelemetryAttributes.AUTH_TOKEN_REFRESH_FAILED,
                TelemetryAttributes.AUTH_REASON to TelemetryAttributes.AUTH_CREDENTIALS_REJECTED,
                level = EventLevel.WARN,
            )
            throw UnauthenticatedException()
        }
        throw exception
    }

    private fun refreshGrant(): TokenGrant {
        val account = accountStore.find() ?: noAccountConnected()
        val response = requestToken(
            mapOf(
                "grant_type" to "refresh_token",
                "refresh_token" to account.refreshToken,
            )
        )
        // Confidential clients aren't guaranteed to get a new refresh token on every refresh —
        // persist it only when Spotify actually sends one, keep the stored one otherwise. The
        // rotated token is persisted before the new access token is published by the cache.
        response.refresh_token?.let { rotated ->
            accountStore.updateRefreshToken(account.spotifyUserId, rotated)
        }
        return TokenGrant(response.access_token, response.expires_in.toLong())
    }

    private fun requestToken(formBody: Map<String, String>): SpotifyTokenResponse {
        return spotifyHttpClient.post(
            url = spotifyConfig.authUri,
            formBody = formBody,
            headers = mapOf(
                "Content-Type" to "application/x-www-form-urlencoded",
                "Authorization" to spotifyConfig.buildAuthorizationHeader(),
            ),
            tokenRequest = true,
        ).parsedBody()
    }

    private fun fetchSpotifyUserId(userAccessToken: String): String {
        return spotifyHttpClient.get(
            url = spotifyConfig.apiUri,
            path = "v1/me",
            headers = mapOf("Authorization" to "Bearer $userAccessToken"),
        ).parsedBody<SpotifyMeResponse>().id
    }

    private fun noAccountConnected(): Nothing = throw UnauthenticatedException()

    companion object {
        private val WHITESPACE = Regex("\\s+")
        private val PLAYLIST_READ_SCOPES = setOf(
            "playlist-read-private",
            "playlist-read-collaborative",
        )
    }
}

private data class SpotifyTokenResponse(
    val access_token: String,
    val token_type: String,
    val scope: String?,
    val expires_in: String,
    val refresh_token: String?,
)

private data class SpotifyMeResponse(val id: String)
