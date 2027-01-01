package com.rafaelfo.labelfollower.config

import com.rafaelfo.labelfollower.models.CatalogInterval
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.springframework.mock.env.MockEnvironment
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class ConfigTest : StringSpec({

    val clock = Clock.fixed(Instant.parse("2027-01-01T12:00:00Z"), ZoneOffset.UTC)

    "reads the configured rolling catalog window" {
        val environment = MockEnvironment().withProperty("catalog.window.rolling", "P6M")

        Config().catalogWindow(environment).interval(clock) shouldBe CatalogInterval(
            since = Instant.parse("2026-07-01T12:00:00Z"),
            until = Instant.parse("2027-01-01T12:00:00Z"),
        )
    }

    "defaults the rolling catalog window to three months" {
        Config().catalogWindow(MockEnvironment()).interval(clock) shouldBe CatalogInterval(
            since = Instant.parse("2026-10-01T12:00:00Z"),
            until = Instant.parse("2027-01-01T12:00:00Z"),
        )
    }

    "fails boot on an invalid rolling catalog window" {
        for (raw in listOf("P0M", "PT0S", "P-3M", "not-a-window")) {
            val environment = MockEnvironment().withProperty("catalog.window.rolling", raw)

            val error = shouldThrow<IllegalArgumentException> {
                Config().catalogWindow(environment)
            }
            error.message.orEmpty() shouldContain "catalog.window.rolling"
        }
    }
})
