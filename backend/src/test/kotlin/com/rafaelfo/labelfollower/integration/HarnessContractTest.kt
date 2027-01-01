package com.rafaelfo.labelfollower.integration

import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldStartWith
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

// Pins the harness contract: the suite takes its database coordinates from its own shared
// container and its app port from the OS, never the dev block. A regression here only shows up as
// a collision once two runs overlap, which is exactly when it is hardest to diagnose.
@Tags("integration")
@IntegrationTest
class HarnessContractTest : StringSpec({

    "the harness publishes the shared container coordinates" {
        System.getProperty("mysql.host") shouldBe TestMySql.host
        System.getProperty("mysql.port") shouldBe TestMySql.mappedPort.toString()
        System.getProperty("mysql.user") shouldBe TestMySql.username
        System.getProperty("mysql.password") shouldBe TestMySql.password
    }

    "the harness publishes a free app port instead of the dev default" {
        val port = System.getProperty("server.port")

        port shouldNotBe null
        port shouldNotBe "8120"
    }

    "the harness points Spotify at its stub instead of the live endpoints" {
        System.getProperty("spotify.authUri") shouldStartWith "http://localhost:"
        System.getProperty("spotify.apiUri") shouldStartWith "http://localhost:"
    }

    "the Spring context boots on the free port against the shared database" {
        val port = System.getProperty("server.port")

        val health = httpGet("http://localhost:$port/health")
        health.statusCode() shouldBe 200
        health.body() shouldContain """"service_name":"mysql-connection""""
        health.body() shouldContain """"is_healthy":true"""

        val internal = httpGet("http://localhost:$port/health/internal")
        internal.statusCode() shouldBe 200
        internal.body() shouldBe """{"is_healthy":true}"""
    }
})

private fun httpGet(url: String): HttpResponse<String> =
    HttpClient.newHttpClient().send(
        HttpRequest.newBuilder(URI.create(url)).GET().build(),
        HttpResponse.BodyHandlers.ofString(),
    )
