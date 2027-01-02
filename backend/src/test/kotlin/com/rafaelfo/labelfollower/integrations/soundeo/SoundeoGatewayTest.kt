package com.rafaelfo.labelfollower.integrations.soundeo

import com.rafaelfo.labelfollower.models.TrackSearchRow
import com.rafaelfo.labelfollower.usecases.TrackSearchFailure
import com.rafaelfo.labelfollower.usecases.TrackSearchResult
import com.rafaelfo.labelfollower.usecases.error.SoundeoUnavailableException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy

class SoundeoGatewayTest : StringSpec({

    "logs in through the form and reuses the snd cookie across queries" {
        withHarness { harness ->
            harness.server.enqueueAll(
                htmlResponse("login-form.html"),
                loginSuccess("session-1"),
                htmlResponse("search-results.html"),
                htmlResponse("search-empty.html"),
            )

            val first = harness.gateway.search("One Night", "Technogen")
            val second = harness.gateway.search("Missing", "Technogen")

            first shouldBe TrackSearchResult.Found(
                listOf(
                    TrackSearchRow(
                        artistLine = "Technogen, Guest",
                        title = "One Night (Extended Mix)",
                        url = "${harness.origin()}/track/12345.html",
                    ),
                    TrackSearchRow(
                        artistLine = "Someone Else",
                        title = "One Night (Original Mix)",
                        url = "${harness.origin()}/track/67890.html",
                    ),
                ),
            )
            second shouldBe TrackSearchResult.Found(emptyList())
            harness.server.requestCount shouldBe 4

            val loginFormRequest = harness.server.takeRequest()
            loginFormRequest.method shouldBe "GET"
            loginFormRequest.path shouldBe "/login"
            val loginRequest = harness.server.takeRequest()
            loginRequest.method shouldBe "POST"
            loginRequest.path shouldBe "/login"
            loginRequest.getHeader("Content-Type") shouldBe "application/x-www-form-urlencoded"
            val loginBody = loginRequest.body.readUtf8()
            loginBody shouldContain "_token=csrf-fixture-token"
            loginBody shouldContain "email=dev%40soundeo.test"
            loginBody shouldContain "password=dev-fixture-password"
            val firstSearch = harness.server.takeRequest()
            firstSearch.path shouldBe "/search?q=One%20Night%20Technogen"
            firstSearch.getHeader("Cookie") shouldBe "snd=session-1"
            val secondSearch = harness.server.takeRequest()
            secondSearch.path shouldBe "/search?q=Missing%20Technogen"
            secondSearch.getHeader("Cookie") shouldBe "snd=session-1"
            harness.pauses shouldBe listOf(1_000L, 1_000L)
        }
    }

    "re-logs in on session loss and retries the search once with the fresh cookie" {
        withHarness { harness ->
            harness.server.enqueueAll(
                htmlResponse("login-form.html"),
                loginSuccess("session-1"),
                MockResponse().setResponseCode(302).setHeader("Location", "/login"),
                htmlResponse("login-form.html"),
                loginSuccess("session-2"),
                htmlResponse("search-results.html"),
            )

            val result = harness.gateway.search("One Night", "Technogen")

            (result as TrackSearchResult.Found).rows.size shouldBe 2
            harness.server.requestCount shouldBe 6
            repeat(3) { harness.server.takeRequest() }
            val reloginForm = harness.server.takeRequest()
            reloginForm.method shouldBe "GET"
            val reloginPost = harness.server.takeRequest()
            reloginPost.method shouldBe "POST"
            val retriedSearch = harness.server.takeRequest()
            retriedSearch.getHeader("Cookie") shouldBe "snd=session-2"
            harness.pauses shouldBe listOf(1_000L, 1_000L)
        }
    }

    "returns a typed per-track failure for an unparseable page" {
        withHarness { harness ->
            harness.server.enqueueAll(
                htmlResponse("login-form.html"),
                loginSuccess("session-1"),
                htmlResponse("search-unparseable.html"),
            )

            harness.gateway.search("One Night", "Technogen") shouldBe
                TrackSearchResult.Failed(TrackSearchFailure.UNPARSEABLE_PAGE)
        }
    }

    "returns a typed per-track failure on a transport failure" {
        withHarness { harness ->
            harness.server.enqueueAll(
                htmlResponse("login-form.html"),
                loginSuccess("session-1"),
                MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST),
            )

            harness.gateway.search("One Night", "Technogen") shouldBe
                TrackSearchResult.Failed(TrackSearchFailure.TRANSPORT_FAILURE)
        }
    }

    "fails loudly with soundeo_unavailable when credentials are missing" {
        withHarness(email = "  ", password = "dev-fixture-password") { harness ->
            shouldThrow<SoundeoUnavailableException> {
                harness.gateway.search("One Night", "Technogen")
            }
            harness.server.requestCount shouldBe 0
        }
    }

    "fails loudly with soundeo_unavailable when the login is rejected" {
        withHarness { harness ->
            harness.server.enqueueAll(
                htmlResponse("login-form.html"),
                htmlResponse("login-form.html"),
            )

            shouldThrow<SoundeoUnavailableException> {
                harness.gateway.search("One Night", "Technogen")
            }
            harness.server.requestCount shouldBe 2
        }
    }

    "returns a typed per-track failure when the session is lost again after re-login" {
        withHarness { harness ->
            harness.server.enqueueAll(
                htmlResponse("login-form.html"),
                loginSuccess("session-1"),
                MockResponse().setResponseCode(302).setHeader("Location", "/login"),
                htmlResponse("login-form.html"),
                loginSuccess("session-2"),
                MockResponse().setResponseCode(401),
            )

            harness.gateway.search("One Night", "Technogen") shouldBe
                TrackSearchResult.Failed(TrackSearchFailure.SESSION_LOST)
            harness.server.requestCount shouldBe 6
        }
    }

    "returns a typed per-track failure on an upstream error status" {
        withHarness { harness ->
            harness.server.enqueueAll(
                htmlResponse("login-form.html"),
                loginSuccess("session-1"),
                MockResponse().setResponseCode(500).setBody("boom"),
            )

            harness.gateway.search("One Night", "Technogen") shouldBe
                TrackSearchResult.Failed(TrackSearchFailure.UPSTREAM_STATUS)
        }
    }

    "establishes a fresh session in ensureAvailable even after a previous search" {
        withHarness { harness ->
            harness.server.enqueueAll(
                htmlResponse("login-form.html"),
                loginSuccess("session-1"),
                htmlResponse("search-empty.html"),
                htmlResponse("login-form.html"),
                loginSuccess("session-2"),
                htmlResponse("search-empty.html"),
            )

            harness.gateway.search("Missing", "Technogen") shouldBe TrackSearchResult.Found(emptyList())
            harness.gateway.ensureAvailable()
            harness.gateway.search("Missing", "Technogen") shouldBe TrackSearchResult.Found(emptyList())

            harness.server.requestCount shouldBe 6
            repeat(3) { harness.server.takeRequest() }
            harness.server.takeRequest().path shouldBe "/login"
            harness.server.takeRequest().method shouldBe "POST"
            harness.server.takeRequest().getHeader("Cookie") shouldBe "snd=session-2"
        }
    }

    "fails loudly with soundeo_unavailable when ensureAvailable's login is rejected" {
        withHarness { harness ->
            harness.server.enqueueAll(
                htmlResponse("login-form.html"),
                htmlResponse("login-form.html"),
            )

            shouldThrow<SoundeoUnavailableException> { harness.gateway.ensureAvailable() }
            harness.server.requestCount shouldBe 2
        }
    }

    "returns an empty row list for an empty results page" {
        withHarness { harness ->
            harness.server.enqueueAll(
                htmlResponse("login-form.html"),
                loginSuccess("session-1"),
                htmlResponse("search-empty.html"),
            )

            val result = harness.gateway.search("One Night", "Technogen")

            (result as TrackSearchResult.Found).rows.shouldBeEmpty()
        }
    }
})

private class SoundeoHarness(
    val server: MockWebServer,
    val gateway: SoundeoGateway,
    val pauses: List<Long>,
) {
    fun origin(): String = "http://${server.hostName}:${server.port}"
}

private fun withHarness(
    email: String? = "dev@soundeo.test",
    password: String? = "dev-fixture-password",
    block: (SoundeoHarness) -> Unit,
) {
    val server = MockWebServer()
    server.start()
    val pauses = mutableListOf<Long>()
    val pacer = SoundeoPacer { millis -> pauses += millis }
    val config = SoundeoConfig(
        email = email,
        password = password,
        baseUri = "http://${server.hostName}:${server.port}",
        requestPaceMillis = 1_000L,
    )
    val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
    val gateway = SoundeoGateway(config, client, pacer)
    try {
        block(SoundeoHarness(server, gateway, pauses))
    } finally {
        server.shutdown()
    }
}

private fun MockWebServer.enqueueAll(vararg responses: MockResponse) {
    for (response in responses) {
        enqueue(response)
    }
}

private fun htmlResponse(fixture: String): MockResponse {
    val body = checkNotNull(SoundeoGatewayTest::class.java.getResource("/soundeo/$fixture")).readText()
    return MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "text/html; charset=utf-8")
        .setBody(body)
}

private fun loginSuccess(cookie: String): MockResponse = MockResponse()
    .setResponseCode(302)
    .setHeader("Location", "/")
    .setHeader("Set-Cookie", "snd=$cookie; Path=/; HttpOnly")
