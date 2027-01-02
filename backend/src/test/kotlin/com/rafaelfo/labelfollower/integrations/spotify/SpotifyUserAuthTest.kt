package com.rafaelfo.labelfollower.integrations.spotify

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.rafaelfo.labelfollower.integrations.database.SpotifyAccountStore
import com.rafaelfo.labelfollower.integrations.database.StoredSpotifyAccount
import com.rafaelfo.labelfollower.usecases.error.UnauthenticatedException
import com.rafaelfo.labelfollower.usecases.error.UpstreamErrorException
import com.rafaelfo.labelfollower.usecases.error.UpstreamInvalidPayloadException
import com.rafaelfo.labelfollower.usecases.telemetry.TelemetryAttributes
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import okhttp3.Response
import okhttp3.ResponseBody
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class SpotifyUserAuthTest : StringSpec({

    val spotifyConfig = SpotifyConfig(
        clientId = "CLIENT_ID",
        clientSecret = "SECRET!!!",
        authUri = "http://auth.example/api/token/",
        apiUri = "http://api.example",
    )
    val spotifyHttpClient = mockk<SpotifyHttpClient>()
    val clock = MutableAuthClock(Instant.parse("2026-01-01T00:00:00Z"))
    lateinit var store: FakeSpotifyAccountStore
    lateinit var auth: SpotifyUserAuth
    lateinit var log: Logger
    lateinit var events: ListAppender<ILoggingEvent>

    beforeEach {
        clearMocks(spotifyHttpClient)
        store = FakeSpotifyAccountStore()
        auth = SpotifyUserAuth(spotifyConfig, spotifyHttpClient, clock, store)
        log = (LoggerFactory.getILoggerFactory() as LoggerContext).getLogger(SpotifyUserAuth::class.java)
        log.level = Level.DEBUG
        events = ListAppender<ILoggingEvent>().also {
            it.context = LoggerFactory.getILoggerFactory() as LoggerContext
            it.start()
            log.addAppender(it)
        }
        every { spotifyHttpClient.get(any(), any(), any(), any()) } returns
            jsonResponse("""{"id":"spotify-user-1"}""")
    }

    afterEach {
        log.detachAppender(events)
    }

    "connect stores the single account and caches the access token" {
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns
            jsonResponse(tokenJson("access-1", refreshToken = "refresh-1", scope = "user-modify"))

        auth.connect(code = "the-code", redirectUri = "http://localhost/callback")

        store.account shouldBe StoredSpotifyAccount(
            spotifyUserId = "spotify-user-1",
            refreshToken = "refresh-1",
            scopes = "user-modify",
        )
        auth.isConnected() shouldBe true
        auth.getSpotifyUserId() shouldBe "spotify-user-1"
        auth.getFreshAccessToken() shouldBe "access-1"
        verify(exactly = 1) {
            spotifyHttpClient.post(
                url = spotifyConfig.authUri,
                formBody = mapOf(
                    "grant_type" to "authorization_code",
                    "code" to "the-code",
                    "redirect_uri" to "http://localhost/callback",
                ),
                headers = any(),
                tokenRequest = true,
            )
        }
    }

    "reports playlist read scopes only when the stored grant carries both" {
        store.account = StoredSpotifyAccount(
            spotifyUserId = "spotify-user-1",
            refreshToken = "refresh-1",
            scopes = "playlist-modify-public playlist-read-private playlist-read-collaborative",
        )
        auth.hasPlaylistReadScopes() shouldBe true

        store.account = StoredSpotifyAccount(
            spotifyUserId = "spotify-user-1",
            refreshToken = "refresh-1",
            scopes = "playlist-modify-public playlist-read-private",
        )
        auth.hasPlaylistReadScopes() shouldBe false

        store.account = StoredSpotifyAccount(
            spotifyUserId = "spotify-user-1",
            refreshToken = "refresh-1",
            scopes = "",
        )
        auth.hasPlaylistReadScopes() shouldBe false

        store.account = null
        auth.hasPlaylistReadScopes() shouldBe false
    }

    "connect rejects a token response without a refresh token" {
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns
            jsonResponse(tokenJson("access-1", refreshToken = null))

        shouldThrow<UpstreamInvalidPayloadException> {
            auth.connect(code = "the-code", redirectUri = "http://localhost/callback")
        }

        store.account shouldBe null
    }

    "disconnect deletes the account and clears the cached access token" {
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns
            jsonResponse(tokenJson("access-1", refreshToken = "refresh-1"))
        auth.connect(code = "the-code", redirectUri = "http://localhost/callback")

        auth.disconnect()

        store.account shouldBe null
        auth.isConnected() shouldBe false

        store.account = StoredSpotifyAccount(
            spotifyUserId = "spotify-user-2",
            refreshToken = "refresh-2",
            scopes = "",
        )
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns
            jsonResponse(tokenJson("access-2", refreshToken = null))
        auth.getFreshAccessToken() shouldBe "access-2"
    }

    "reuses a cached token with more than sixty seconds remaining and refreshes otherwise" {
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns
            jsonResponse(tokenJson("access-1", refreshToken = "refresh-1"))
        auth.connect(code = "the-code", redirectUri = "http://localhost/callback")

        clock.advanceSeconds(3000)
        auth.getFreshAccessToken() shouldBe "access-1"
        verify(exactly = 1) { spotifyHttpClient.post(any(), any(), any(), any(), any()) }

        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns
            jsonResponse(tokenJson("access-2", refreshToken = null))
        clock.advanceSeconds(541)
        auth.getFreshAccessToken() shouldBe "access-2"
        verify(exactly = 2) { spotifyHttpClient.post(any(), any(), any(), any(), any()) }
    }

    "persists a rotated refresh token before publishing the new access token" {
        store.account = StoredSpotifyAccount(
            spotifyUserId = "spotify-user-1",
            refreshToken = "refresh-1",
            scopes = "user-modify",
        )
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns
            jsonResponse(tokenJson("access-2", refreshToken = "refresh-2"))

        auth.getFreshAccessToken() shouldBe "access-2"

        store.account?.refreshToken shouldBe "refresh-2"
        verify {
            spotifyHttpClient.post(
                url = spotifyConfig.authUri,
                formBody = mapOf(
                    "grant_type" to "refresh_token",
                    "refresh_token" to "refresh-1",
                ),
                headers = any(),
                tokenRequest = true,
            )
        }
    }

    "fails the refresh and does not publish a token when persisting a rotated refresh token fails" {
        store.account = StoredSpotifyAccount(
            spotifyUserId = "spotify-user-1",
            refreshToken = "refresh-1",
            scopes = "user-modify",
        )
        store.failRefreshTokenUpdate = true
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns
            jsonResponse(tokenJson("access-2", refreshToken = "refresh-2"))

        shouldThrow<IllegalStateException> { auth.getFreshAccessToken() }

        store.account?.refreshToken shouldBe "refresh-1"
        store.failRefreshTokenUpdate = false
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns
            jsonResponse(tokenJson("access-3", refreshToken = null))
        auth.getFreshAccessToken() shouldBe "access-3"
        verify(exactly = 2) { spotifyHttpClient.post(any(), any(), any(), any(), any()) }
    }

    "invalid_grant deletes the account, clears the cache, warns and surfaces unauthenticated" {
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns
            jsonResponse(tokenJson("access-old", refreshToken = "refresh-secret"))
        auth.connect(code = "the-code", redirectUri = "http://localhost/callback")

        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } throws
            TokenEndpointRejectedException(400, "invalid_grant")

        shouldThrow<UnauthenticatedException> {
            auth.withFreshAccessToken { throw UnauthenticatedException() }
        }

        store.account shouldBe null
        auth.isConnected() shouldBe false
        val event = events.list.single { it.message == TelemetryAttributes.AUTH_TOKEN_REFRESH_FAILED }
        event.level shouldBe Level.WARN
        event.mdcPropertyMap[TelemetryAttributes.AUTH_REASON] shouldBe
            TelemetryAttributes.AUTH_CREDENTIALS_REJECTED
        event.formattedMessage.contains("refresh-secret") shouldBe false
        event.formattedMessage.contains("access-old") shouldBe false
        event.mdcPropertyMap.values shouldNotContain "refresh-secret"
        event.mdcPropertyMap.values shouldNotContain "access-old"

        store.account = StoredSpotifyAccount(
            spotifyUserId = "spotify-user-1",
            refreshToken = "refresh-secret",
            scopes = "user-modify",
        )
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns
            jsonResponse(tokenJson("access-new", refreshToken = null))
        auth.getFreshAccessToken() shouldBe "access-new"
    }

    "other token endpoint client errors keep the account row and surface unauthenticated" {
        store.account = StoredSpotifyAccount(
            spotifyUserId = "spotify-user-1",
            refreshToken = "refresh-1",
            scopes = "user-modify",
        )
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } throws
            TokenEndpointRejectedException(400, "invalid_request")

        shouldThrow<UnauthenticatedException> { auth.getFreshAccessToken() }

        store.account shouldNotBe null
        store.account?.refreshToken shouldBe "refresh-1"
        events.list.shouldBeEmpty()
    }

    "token endpoint upstream failures surface upstream_error with the row intact and no retry" {
        store.account = StoredSpotifyAccount(
            spotifyUserId = "spotify-user-1",
            refreshToken = "refresh-1",
            scopes = "user-modify",
        )
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } throws
            UpstreamErrorException()

        shouldThrow<UpstreamErrorException> { auth.getFreshAccessToken() }

        store.account shouldNotBe null
        verify(exactly = 1) { spotifyHttpClient.post(any(), any(), any(), any(), any()) }
        events.list.shouldBeEmpty()
    }

    "a failed forced refresh leaves the cached token untouched" {
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns
            jsonResponse(tokenJson("access-old", refreshToken = "refresh-1"))
        auth.connect(code = "the-code", redirectUri = "http://localhost/callback")

        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } throws
            UpstreamErrorException()
        shouldThrow<UpstreamErrorException> {
            auth.withFreshAccessToken { throw UnauthenticatedException() }
        }

        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns
            jsonResponse(tokenJson("access-unused", refreshToken = null))
        auth.getFreshAccessToken() shouldBe "access-old"
        verify(exactly = 2) { spotifyHttpClient.post(any(), any(), any(), any(), any()) }
    }

    "a data-call 401 force-refreshes through the lock and retries the call exactly once" {
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns
            jsonResponse(tokenJson("access-old", refreshToken = "refresh-1"))
        auth.connect(code = "the-code", redirectUri = "http://localhost/callback")

        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns
            jsonResponse(tokenJson("access-new", refreshToken = null))
        val result = auth.withFreshAccessToken { token ->
            if (token == "access-old") throw UnauthenticatedException()
            "retried-with-$token"
        }

        result shouldBe "retried-with-access-new"
        store.account?.refreshToken shouldBe "refresh-1"
    }

    "a second data-call 401 surfaces unauthenticated without another refresh" {
        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns
            jsonResponse(tokenJson("access-old", refreshToken = "refresh-1"))
        auth.connect(code = "the-code", redirectUri = "http://localhost/callback")

        every { spotifyHttpClient.post(any(), any(), any(), any(), any()) } returns
            jsonResponse(tokenJson("access-new", refreshToken = null))

        shouldThrow<UnauthenticatedException> {
            auth.withFreshAccessToken { throw UnauthenticatedException() }
        }

        verify(exactly = 2) { spotifyHttpClient.post(any(), any(), any(), any(), any()) }
    }
})

private class MutableAuthClock(private var now: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = this
    override fun instant(): Instant = now
    fun advanceSeconds(seconds: Long) {
        now = now.plusSeconds(seconds)
    }
}

internal class FakeSpotifyAccountStore : SpotifyAccountStore {
    var account: StoredSpotifyAccount? = null
    var failRefreshTokenUpdate: Boolean = false

    override fun find(): StoredSpotifyAccount? = account

    override fun replace(account: StoredSpotifyAccount) {
        this.account = account
    }

    override fun updateRefreshToken(spotifyUserId: String, refreshToken: String) {
        if (failRefreshTokenUpdate) {
            throw IllegalStateException("database write failed")
        }
        val current = account ?: error("missing account")
        account = current.copy(refreshToken = refreshToken)
    }

    override fun delete() {
        account = null
    }
}

private fun jsonResponse(json: String): Response {
    val body = mockk<ResponseBody>()
    every { body.string() } returns json
    val response = mockk<Response>()
    every { response.isSuccessful } returns true
    every { response.body } returns body
    return response
}

private fun tokenJson(
    accessToken: String,
    refreshToken: String?,
    scope: String? = "user-modify",
): String {
    val scopeField = scope?.let { ""","scope":"$it"""" }.orEmpty()
    val refreshField = refreshToken?.let { ""","refresh_token":"$it"""" }.orEmpty()
    return """{"access_token":"$accessToken","token_type":"Bearer","expires_in":"3600"$scopeField$refreshField}"""
}
