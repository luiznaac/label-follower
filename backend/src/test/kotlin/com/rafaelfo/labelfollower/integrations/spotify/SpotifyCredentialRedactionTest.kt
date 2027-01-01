package com.rafaelfo.labelfollower.integrations.spotify

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.rafaelfo.labelfollower.config.telemetry.renderedForSecretScan
import com.rafaelfo.labelfollower.integrations.database.StoredSpotifyAccount
import com.rafaelfo.labelfollower.integrations.httputils.RafaHttp
import com.rafaelfo.labelfollower.usecases.error.UnauthenticatedException
import com.rafaelfo.labelfollower.usecases.error.UpstreamErrorException
import com.rafaelfo.labelfollower.usecases.error.UpstreamInvalidPayloadException
import com.rafaelfo.labelfollower.usecases.telemetry.TelemetryAttributes
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.slf4j.LoggerFactory
import java.io.Closeable
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64

private const val CLIENT_ID = "PUBLIC_CLIENT_ID"
private const val CLIENT_SECRET = "CLIENT_SECRET_VALUE_123"
private const val AUTH_CODE = "OAUTH_CODE_VALUE_456"
private const val ACCESS_TOKEN = "ACCESS_TOKEN_VALUE_789"
private const val REFRESH_TOKEN = "REFRESH_TOKEN_VALUE_000"
private const val REDIRECT_URI = "http://127.0.0.1:8123/callback"
private const val SPOTIFY_USER_ID = "spotify-user-1"

class SpotifyCredentialRedactionTest : StringSpec({

    "a rejected connect code exchange emits no oauth code, token or authorization header" {
        RedactionHarness().use { harness ->
            harness.enqueueResponses(MockResponse().setResponseCode(400).setBody("""{"error":"invalid_grant"}"""))

            shouldThrow<UnauthenticatedException> {
                harness.auth.connect(AUTH_CODE, REDIRECT_URI)
            }

            harness.assertRequestWasLogged()
            harness.assertNoSecretsEmitted()
            harness.store.account shouldBe null
        }
    }

    "a connect token endpoint outage emits no oauth code, token or authorization header" {
        RedactionHarness().use { harness ->
            harness.enqueueResponses(MockResponse().setResponseCode(500))

            shouldThrow<UpstreamErrorException> {
                harness.auth.connect(AUTH_CODE, REDIRECT_URI)
            }

            harness.assertRequestWasLogged()
            harness.assertNoSecretsEmitted()
            harness.store.account shouldBe null
        }
    }

    "an incomplete connect token response emits no access token or authorization header" {
        RedactionHarness().use { harness ->
            harness.enqueueResponses(
                MockResponse().setResponseCode(200).setBody(
                    """{"access_token":"$ACCESS_TOKEN","token_type":"Bearer","expires_in":"3600"}""",
                ),
                MockResponse().setResponseCode(200).setBody("""{"id":"$SPOTIFY_USER_ID"}"""),
            )

            shouldThrow<UpstreamInvalidPayloadException> {
                harness.auth.connect(AUTH_CODE, REDIRECT_URI)
            }

            harness.assertRequestWasLogged()
            harness.assertNoSecretsEmitted()
            harness.store.account shouldBe null
        }
    }

    "a connect profile lookup failure emits no access token or authorization header" {
        RedactionHarness().use { harness ->
            harness.enqueueResponses(
                MockResponse().setResponseCode(200).setBody(
                    """{"access_token":"$ACCESS_TOKEN","refresh_token":"$REFRESH_TOKEN",""" +
                        """"token_type":"Bearer","expires_in":"3600"}""",
                ),
                MockResponse().setResponseCode(401),
            )

            shouldThrow<UnauthenticatedException> {
                harness.auth.connect(AUTH_CODE, REDIRECT_URI)
            }

            harness.assertRequestWasLogged()
            harness.assertNoSecretsEmitted()
            harness.store.account shouldBe null
        }
    }

    "an invalid_grant refresh failure emits no refresh token, access token or authorization header" {
        RedactionHarness().use { harness ->
            harness.store.account = StoredSpotifyAccount(SPOTIFY_USER_ID, REFRESH_TOKEN, "user-modify")
            harness.enqueueResponses(MockResponse().setResponseCode(400).setBody("""{"error":"invalid_grant"}"""))

            shouldThrow<UnauthenticatedException> { harness.auth.getFreshAccessToken() }

            harness.events.list.any { it.message == TelemetryAttributes.AUTH_TOKEN_REFRESH_FAILED } shouldBe true
            harness.assertRequestWasLogged()
            harness.assertNoSecretsEmitted()
            harness.store.account shouldBe null
        }
    }

    "a token refresh outage emits no refresh token, access token or authorization header" {
        RedactionHarness().use { harness ->
            harness.store.account = StoredSpotifyAccount(SPOTIFY_USER_ID, REFRESH_TOKEN, "user-modify")
            harness.enqueueResponses(MockResponse().setResponseCode(500))

            shouldThrow<UpstreamErrorException> { harness.auth.getFreshAccessToken() }

            harness.assertRequestWasLogged()
            harness.assertNoSecretsEmitted()
            harness.store.account?.refreshToken shouldBe REFRESH_TOKEN
        }
    }

    "a client-credentials token failure emits no authorization header or client secret" {
        RedactionHarness().use { harness ->
            harness.enqueueResponses(MockResponse().setResponseCode(400).setBody("""{"error":"invalid_client"}"""))

            shouldThrow<UnauthenticatedException> { harness.clientAuth.getToken() }

            harness.assertRequestWasLogged()
            harness.assertNoSecretsEmitted()
        }
    }
})

private class RedactionHarness : Closeable {

    val server = MockWebServer()
    val store = FakeSpotifyAccountStore()
    val events = ListAppender<ILoggingEvent>()
    val auth: SpotifyUserAuth
    val clientAuth: SpotifyAuth
    private val context = LoggerFactory.getILoggerFactory() as LoggerContext
    private val capturedLoggers = listOf(
        context.getLogger(SpotifyUserAuth::class.java),
        context.getLogger(SpotifyAuth::class.java),
        context.getLogger(RafaHttp::class.java),
    )

    init {
        server.start()
        val origin = "http://${server.hostName}:${server.port}"
        val config = SpotifyConfig(
            clientId = CLIENT_ID,
            clientSecret = CLIENT_SECRET,
            authUri = "$origin/api/token",
            apiUri = origin,
        )
        val clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC)
        val httpClient = SpotifyHttpClient(
            rafaHttp = RafaHttp(OkHttpClient.Builder().retryOnConnectionFailure(false).build()),
            clock = clock,
            sleeper = Sleeper { },
            jitter = JitterSource { it },
        )
        auth = SpotifyUserAuth(config, httpClient, clock, store)
        clientAuth = SpotifyAuth(config, httpClient, clock)
        events.context = context
        events.start()
        for (log in capturedLoggers) {
            log.level = Level.DEBUG
            log.addAppender(events)
        }
    }

    fun enqueueResponses(vararg responses: MockResponse) {
        for (response in responses) {
            server.enqueue(response)
        }
    }

    fun assertRequestWasLogged() {
        events.list.any { it.message == TelemetryAttributes.HTTP_REQUEST_SENT } shouldBe true
    }

    fun assertNoSecretsEmitted() {
        val rendered = events.list.joinToString("\n") { it.renderedForSecretScan() }
        for (secret in secrets()) {
            rendered shouldNotContain secret
        }
        rendered shouldNotContain "Basic "
        rendered shouldNotContain "Bearer "
    }

    override fun close() {
        for (log in capturedLoggers) {
            log.detachAppender(events)
        }
        server.shutdown()
    }

    private fun secrets(): List<String> = listOf(
        AUTH_CODE,
        ACCESS_TOKEN,
        REFRESH_TOKEN,
        CLIENT_SECRET,
        Base64.getEncoder().encodeToString("$CLIENT_ID:$CLIENT_SECRET".toByteArray()),
    )
}
