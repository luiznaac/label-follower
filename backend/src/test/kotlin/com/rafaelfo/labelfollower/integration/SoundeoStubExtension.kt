package com.rafaelfo.labelfollower.integration

import io.kotest.core.extensions.Extension
import io.kotest.core.listeners.AfterProjectListener
import io.kotest.core.listeners.BeforeProjectListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

// One Soundeo MockWebServer per integration JVM, published as the SOUNDEO_* system properties
// before any Spring context boots so the real SoundeoGateway points at the stub instead of the
// live service. Credentials are the fixture pair.
object SoundeoStubExtension : Extension, BeforeProjectListener, AfterProjectListener {

    val stub = SoundeoStub()
    private val server = MockWebServer()

    override suspend fun beforeProject() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = stub.handle(request)
        }
        server.start()
        System.setProperty("SOUNDEO_BASE_URI", "http://${server.hostName}:${server.port}")
        System.setProperty("SOUNDEO_EMAIL", SoundeoStub.DEFAULT_EMAIL)
        System.setProperty("SOUNDEO_PASSWORD", SoundeoStub.DEFAULT_PASSWORD)
    }

    override suspend fun afterProject() {
        server.shutdown()
    }
}
