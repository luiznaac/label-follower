package com.rafaelfo.labelfollower.integrations.httputils

import com.rafaelfo.labelfollower.usecases.error.UpstreamErrorException
import com.rafaelfo.labelfollower.usecases.error.UpstreamInvalidPayloadException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer

class ResponseHelpersTest : StringSpec({

    "parses a successful JSON body with the shared mapper" {
        withServer(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"access_token":"token","token_type":"Bearer","expires_in":"3600"}"""),
        ) { server, rafaHttp ->
            val response = rafaHttp.post(
                url = server.url("/token").toString(),
                formBody = mapOf("grant_type" to "client_credentials"),
                headers = emptyMap(),
            )

            response.parsedBody<AuthPayload>() shouldBe AuthPayload("token", "Bearer", "3600")
            response.close()
        }
    }

    "checks the status before parsing" {
        withServer(
            MockResponse()
                .setResponseCode(500)
                .setBody("""{"access_token":"token","token_type":"Bearer","expires_in":"3600"}"""),
        ) { server, rafaHttp ->
            val response = rafaHttp.post(
                url = server.url("/token").toString(),
                formBody = mapOf("grant_type" to "client_credentials"),
                headers = emptyMap(),
            )

            shouldThrow<UpstreamErrorException> { response.parsedBody<AuthPayload>() }
            response.close()
        }
    }

    "maps an unparseable payload to upstream_invalid_payload" {
        withServer(MockResponse().setResponseCode(200).setBody("not-json")) { server, rafaHttp ->
            val response = rafaHttp.post(
                url = server.url("/token").toString(),
                formBody = mapOf("grant_type" to "client_credentials"),
                headers = emptyMap(),
            )

            shouldThrow<UpstreamInvalidPayloadException> { response.parsedBody<AuthPayload>() }
            response.close()
        }
    }

    "maps a missing domain-required payload field to upstream_invalid_payload" {
        withServer(MockResponse().setResponseCode(200).setBody("{}")) { server, rafaHttp ->
            val response = rafaHttp.post(
                url = server.url("/token").toString(),
                formBody = mapOf("grant_type" to "client_credentials"),
                headers = emptyMap(),
            )

            shouldThrow<UpstreamInvalidPayloadException> { response.parsedBody<AuthPayload>() }
            response.close()
        }
    }

    "serializes outbound JSON with the shared mapper" {
        mapOf("name" to "List").toJson() shouldBe """{"name":"List"}"""
    }
})

private data class AuthPayload(
    val access_token: String,
    val token_type: String,
    val expires_in: String,
)

private fun withServer(
    response: MockResponse,
    block: (MockWebServer, RafaHttp) -> Unit,
) {
    val server = MockWebServer()
    server.enqueue(response)
    server.start()
    try {
        block(server, RafaHttp(OkHttpClient()))
    } finally {
        server.shutdown()
    }
}
