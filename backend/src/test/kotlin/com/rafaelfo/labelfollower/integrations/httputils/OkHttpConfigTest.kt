package com.rafaelfo.labelfollower.integrations.httputils

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class OkHttpConfigTest : StringSpec({

    "configures per-attempt timeouts and disables transport-level retry" {
        val client = outboundOkHttpClient()

        client.connectTimeoutMillis shouldBe 10_000
        client.readTimeoutMillis shouldBe 15_000
        client.writeTimeoutMillis shouldBe 15_000
        client.callTimeoutMillis shouldBe 30_000
        client.retryOnConnectionFailure shouldBe false
    }
})
