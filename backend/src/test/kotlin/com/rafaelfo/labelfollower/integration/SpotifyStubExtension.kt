package com.rafaelfo.labelfollower.integration

import io.kotest.core.extensions.Extension
import io.kotest.core.listeners.AfterProjectListener
import io.kotest.core.listeners.BeforeProjectListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

// Starts one Spotify MockWebServer per integration JVM and publishes its coordinates as system
// properties before any Spring context resolves `spotify.*`, so every integration spec boots the
// real Spotify adapters pointed at the fixture instead of the live endpoints. Specs configure the
// catalog and one-shot faults through `stub` before each test.
object SpotifyStubExtension : Extension, BeforeProjectListener, AfterProjectListener {

    val stub = SpotifyStub()
    private val server = MockWebServer()

    override suspend fun beforeProject() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = stub.handle(request)
        }
        server.start()
        System.setProperty("spotify.authUri", server.url("/api/token").toString())
        System.setProperty("spotify.apiUri", "http://${server.hostName}:${server.port}")
    }

    override suspend fun afterProject() {
        server.shutdown()
    }
}
