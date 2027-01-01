package com.rafaelfo.labelfollower.integrations.spotify

import com.rafaelfo.labelfollower.api.ErrorTaxonomy
import com.rafaelfo.labelfollower.integrations.httputils.RafaHttp
import com.rafaelfo.labelfollower.integrations.httputils.parsedBody
import com.rafaelfo.labelfollower.usecases.error.PermissionDeniedException
import com.rafaelfo.labelfollower.usecases.error.UnauthenticatedException
import com.rafaelfo.labelfollower.usecases.error.UpstreamErrorException
import com.rafaelfo.labelfollower.usecases.error.UpstreamInvalidPayloadException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.longs.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldNotContain
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit

class SpotifyHttpClientTest : StringSpec({

    "retries a safe GET on 5xx up to three attempts with exponential full-jitter backoff" {
        withClient { harness ->
            harness.server.enqueueAll(
                MockResponse().setResponseCode(503),
                MockResponse().setResponseCode(503),
                MockResponse().setResponseCode(200).setBody("{}"),
            )

            val response = harness.get()

            response.isSuccessful shouldBe true
            response.close()
            harness.server.requestCount shouldBe 3
            harness.jitterBounds shouldBe listOf(250L, 500L)
            harness.sleeps shouldBe listOf(250L, 500L)
        }
    }

    "fails with upstream_error after exhausting the GET retry budget" {
        withClient { harness ->
            harness.server.enqueueAll(
                MockResponse().setResponseCode(500),
                MockResponse().setResponseCode(500),
                MockResponse().setResponseCode(500),
            )

            shouldThrow<UpstreamErrorException> { harness.get() }

            harness.server.requestCount shouldBe 3
            harness.sleeps shouldBe listOf(250L, 500L)
        }
    }

    "retries a safe GET on a transport error" {
        withClient { harness ->
            harness.server.enqueueAll(
                MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST),
                MockResponse().setResponseCode(200).setBody("{}"),
            )

            val response = harness.get()

            response.isSuccessful shouldBe true
            response.close()
            harness.jitterBounds shouldBe listOf(250L)
            harness.sleeps shouldBe listOf(250L)
        }
    }

    "maps a GET timeout after the retry budget to upstream_error" {
        withClient(
            configureClient = { builder -> builder.readTimeout(100, TimeUnit.MILLISECONDS) },
        ) { harness ->
            harness.server.enqueueAll(
                MockResponse().setResponseCode(200).setHeadersDelay(1, TimeUnit.SECONDS),
                MockResponse().setResponseCode(200).setHeadersDelay(1, TimeUnit.SECONDS),
                MockResponse().setResponseCode(200).setHeadersDelay(1, TimeUnit.SECONDS),
            )

            shouldThrow<UpstreamErrorException> { harness.get() }

            harness.server.requestCount shouldBe 3
            harness.sleeps shouldBe listOf(250L, 500L)
        }
    }

    "does not retry a safe GET on 401" {
        withClient { harness ->
            harness.server.enqueueAll(MockResponse().setResponseCode(401))

            shouldThrow<UnauthenticatedException> { harness.get() }

            harness.server.requestCount shouldBe 1
            harness.sleeps.shouldBeEmpty()
        }
    }

    "maps a 403 to permission_denied without retrying" {
        withClient { harness ->
            harness.server.enqueueAll(MockResponse().setResponseCode(403))

            shouldThrow<PermissionDeniedException> { harness.get() }

            harness.server.requestCount shouldBe 1
            harness.sleeps.shouldBeEmpty()
        }
    }

    "maps a remaining 4xx to upstream_error without retrying" {
        withClient { harness ->
            harness.server.enqueueAll(MockResponse().setResponseCode(404))

            shouldThrow<UpstreamErrorException> { harness.get() }

            harness.server.requestCount shouldBe 1
            harness.sleeps.shouldBeEmpty()
        }
    }

    "honours a short Retry-After on 429 within the GET attempt budget" {
        withClient { harness ->
            harness.server.enqueueAll(
                rateLimited(retryAfter = "2"),
                MockResponse().setResponseCode(200).setBody("{}"),
            )

            val response = harness.get()

            response.isSuccessful shouldBe true
            response.close()
            harness.server.requestCount shouldBe 2
            harness.sleeps shouldBe listOf(2_000L)
        }
    }

    "fails fast when 429 Retry-After exceeds five seconds" {
        withClient { harness ->
            harness.server.enqueueAll(rateLimited(retryAfter = "6"))

            shouldThrow<UpstreamErrorException> { harness.get() }

            harness.server.requestCount shouldBe 1
            harness.sleeps.shouldBeEmpty()
        }
    }

    "fails fast when 429 carries no Retry-After" {
        withClient { harness ->
            harness.server.enqueueAll(rateLimited())

            shouldThrow<UpstreamErrorException> { harness.get() }

            harness.server.requestCount shouldBe 1
            harness.sleeps.shouldBeEmpty()
        }
    }

    "never retries QUOTA_EXCEEDED even with a short Retry-After" {
        withClient { harness ->
            harness.server.enqueueAll(rateLimited(retryAfter = "1", reason = "QUOTA_EXCEEDED"))

            shouldThrow<UpstreamErrorException> { harness.get() }

            harness.server.requestCount shouldBe 1
            harness.sleeps.shouldBeEmpty()
        }
    }

    "never retries QUOTA_EXCEEDED on a 5xx envelope" {
        withClient { harness ->
            harness.server.enqueueAll(
                MockResponse().setResponseCode(503).setBody("""{"error":{"reason":"QUOTA_EXCEEDED"}}"""),
                MockResponse().setResponseCode(200).setBody("{}"),
            )

            shouldThrow<UpstreamErrorException> { harness.get() }

            harness.server.requestCount shouldBe 1
            harness.sleeps.shouldBeEmpty()
        }
    }

    "does not retry a GET when the per-call retryable flag is false" {
        withClient { harness ->
            harness.server.enqueueAll(
                MockResponse().setResponseCode(503),
                MockResponse().setResponseCode(200).setBody("{}"),
            )

            shouldThrow<UpstreamErrorException> { harness.get(retryable = false) }

            harness.server.requestCount shouldBe 1
            harness.sleeps.shouldBeEmpty()
        }
    }

    "keeps 429 retries within the shared attempt budget" {
        withClient { harness ->
            harness.server.enqueueAll(
                rateLimited(retryAfter = "1"),
                rateLimited(retryAfter = "1"),
                MockResponse().setResponseCode(200).setBody("{}"),
            )

            val response = harness.get()

            response.isSuccessful shouldBe true
            response.close()
            harness.server.requestCount shouldBe 3
            harness.sleeps shouldBe listOf(1_000L, 1_000L)
        }
    }

    "caps added wait at ten seconds per call" {
        withClient { harness ->
            harness.server.enqueueAll(
                rateLimited(retryAfter = "5"),
                rateLimited(retryAfter = "5"),
                rateLimited(retryAfter = "5"),
            )

            shouldThrow<UpstreamErrorException> { harness.get() }

            harness.server.requestCount shouldBe 3
            harness.sleeps shouldBe listOf(5_000L, 5_000L)
            harness.sleeps.sum() shouldBeLessThanOrEqual 10_000L
        }
    }

    "fails fast when the added-wait cap would be exceeded" {
        withClient(
            advanceOnSleep = { millis -> millis + 1_000L },
        ) { harness ->
            harness.server.enqueueAll(
                rateLimited(retryAfter = "5"),
                rateLimited(retryAfter = "5"),
            )

            shouldThrow<UpstreamErrorException> { harness.get() }

            harness.server.requestCount shouldBe 2
            harness.sleeps shouldBe listOf(5_000L)
        }
    }

    "never retries playlist writes" {
        withClient { harness ->
            harness.server.enqueueAll(MockResponse().setResponseCode(503))

            shouldThrow<UpstreamErrorException> { harness.post() }

            harness.server.requestCount shouldBe 1
            harness.sleeps.shouldBeEmpty()
        }
    }

    "never retries a token refresh grant on 5xx" {
        withClient { harness ->
            harness.server.enqueueAll(
                MockResponse().setResponseCode(500),
                MockResponse().setResponseCode(200).setBody("{}"),
            )

            shouldThrow<UpstreamErrorException> { harness.postToken() }

            harness.server.requestCount shouldBe 1
            harness.sleeps.shouldBeEmpty()
        }
    }

    "maps a 429 token endpoint error to unauthenticated instead of retrying it" {
        withClient { harness ->
            harness.server.enqueueAll(rateLimited(retryAfter = "1"))

            shouldThrow<UnauthenticatedException> { harness.postToken() }

            harness.server.requestCount shouldBe 1
            harness.sleeps.shouldBeEmpty()
        }
    }

    "identifies a 400 invalid_grant token rejection for account cleanup" {
        withClient { harness ->
            harness.server.enqueueAll(
                MockResponse().setResponseCode(400).setBody("""{"error":"invalid_grant"}"""),
            )

            val exception = shouldThrow<TokenEndpointRejectedException> { harness.postToken() }

            exception.isInvalidGrant shouldBe true
            harness.server.requestCount shouldBe 1
        }
    }

    "maps token-endpoint credential rejection to unauthenticated" {
        withClient { harness ->
            harness.server.enqueueAll(
                MockResponse().setResponseCode(400).setBody("""{"error":"invalid_grant"}"""),
            )

            shouldThrow<UnauthenticatedException> { harness.postToken() }

            harness.server.requestCount shouldBe 1
            harness.sleeps.shouldBeEmpty()
        }
    }

    "maps an unparseable successful payload to upstream_invalid_payload" {
        withClient { harness ->
            harness.server.enqueueAll(MockResponse().setResponseCode(200).setBody("not-json"))

            val response = harness.get()

            shouldThrow<UpstreamInvalidPayloadException> { response.parsedBody<RequiredPayload>() }
            response.close()
        }
    }

    "never leaks raw upstream text into a client-facing detail" {
        val secret = "SECRET_UPSTREAM_TEXT"
        withClient { harness ->
            harness.server.enqueueAll(
                MockResponse().setResponseCode(500).setBody("""{"error":{"message":"$secret"}}"""),
            )

            val exception = shouldThrow<UpstreamErrorException> { harness.get() }

            exception.message shouldNotBe null
            exception.message!!.shouldNotContain(secret)
            ErrorTaxonomy.describe(exception).detail.shouldNotContain(secret)
        }
    }

    "full jitter source returns a delay inside the requested bound" {
        val jitter = RandomJitterSource()

        repeat(100) {
            val delay = jitter.nextDelayMillis(250)

            delay shouldBeLessThanOrEqual 250L
            (delay >= 0L) shouldBe true
        }
    }
})

private data class RequiredPayload(val id: String)

private class FakeClock(var nowMillis: Long = 0) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = this
    override fun instant(): Instant = Instant.ofEpochMilli(nowMillis)
}

private class Harness(
    val server: MockWebServer,
    val client: SpotifyHttpClient,
    val jitterBounds: List<Long>,
    val sleeps: List<Long>,
) {
    fun get(retryable: Boolean = true) = client.get(
        url = "http://${server.hostName}:${server.port}",
        path = "v1/albums/album-1",
        headers = mapOf("Authorization" to "Bearer token"),
        retryable = retryable,
    )

    fun post() = client.post(
        url = server.url("/v1/playlists").toString(),
        body = mapOf("name" to "List"),
        headers = mapOf("Authorization" to "Bearer token"),
    )

    fun postToken() = client.post(
        url = server.url("/api/token/").toString(),
        formBody = mapOf("grant_type" to "client_credentials"),
        headers = mapOf("Authorization" to "Basic abc"),
        tokenRequest = true,
    )
}

private fun withClient(
    configureClient: (OkHttpClient.Builder) -> Unit = {},
    advanceOnSleep: (Long) -> Long = { it },
    block: (Harness) -> Unit,
) {
    val server = MockWebServer()
    server.start()
    val clock = FakeClock()
    val sleeps = mutableListOf<Long>()
    val jitterBounds = mutableListOf<Long>()
    val sleeper = Sleeper { millis ->
        sleeps += millis
        clock.nowMillis += advanceOnSleep(millis)
    }
    val jitter = JitterSource { upperBound ->
        jitterBounds += upperBound
        upperBound
    }
    val clientBuilder = OkHttpClient.Builder().retryOnConnectionFailure(false)
    configureClient(clientBuilder)
    val rafaHttp = RafaHttp(clientBuilder.build())
    val client = SpotifyHttpClient(rafaHttp, clock, sleeper, jitter)

    try {
        block(Harness(server, client, jitterBounds, sleeps))
    } finally {
        server.shutdown()
    }
}

private fun MockWebServer.enqueueAll(vararg responses: MockResponse) {
    for (response in responses) {
        enqueue(response)
    }
}

private fun rateLimited(
    retryAfter: String? = null,
    reason: String? = null,
): MockResponse {
    val reasonField = reason?.let { ""","reason":"$it"""" }.orEmpty()
    val response = MockResponse()
        .setResponseCode(429)
        .setBody("""{"error":{"status":429,"message":"rate limited"$reasonField}}""")
    if (retryAfter != null) {
        response.setHeader("Retry-After", retryAfter)
    }
    return response
}
