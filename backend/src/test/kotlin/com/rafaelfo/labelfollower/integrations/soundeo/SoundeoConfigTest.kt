package com.rafaelfo.labelfollower.integrations.soundeo

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.springframework.mock.env.MockEnvironment

class SoundeoConfigTest : StringSpec({

    "reads credentials from the environment with no defaults and defaults the base URI" {
        val config = SoundeoConfiguration(MockEnvironment()).soundeoConfig()

        config.email shouldBe null
        config.password shouldBe null
        config.baseUri shouldBe "https://soundeo.com"
    }

    "builds the Soundeo client to retry stale pooled connections" {
        soundeoOkHttpClient().retryOnConnectionFailure shouldBe true
    }

    "reads the credentials and base URI override from the environment" {
        val environment = MockEnvironment()
            .withProperty("SOUNDEO_EMAIL", "dev@soundeo.test")
            .withProperty("SOUNDEO_PASSWORD", "dev-fixture-password")
            .withProperty("SOUNDEO_BASE_URI", "http://127.0.0.1:8125/")

        val config = SoundeoConfiguration(environment).soundeoConfig()

        config.email shouldBe "dev@soundeo.test"
        config.password shouldBe "dev-fixture-password"
        config.baseUri shouldBe "http://127.0.0.1:8125"
    }
})
