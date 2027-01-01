package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.CatalogInterval
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class CatalogWindowTest : StringSpec({

    val clock = Clock.fixed(Instant.parse("2027-01-01T12:00:00Z"), ZoneOffset.UTC)

    "defaults to a three-calendar-month rolling window resolved from the clock" {
        val window = CatalogWindow.parse(CatalogWindow.DEFAULT)

        window.interval(clock) shouldBe CatalogInterval(
            since = Instant.parse("2026-10-01T12:00:00Z"),
            until = Instant.parse("2027-01-01T12:00:00Z"),
        )
    }

    "accepts an ISO-8601 calendar period with years and months" {
        val window = CatalogWindow.parse("P1Y2M")

        window.interval(clock) shouldBe CatalogInterval(
            since = Instant.parse("2025-11-01T12:00:00Z"),
            until = Instant.parse("2027-01-01T12:00:00Z"),
        )
    }

    "accepts an ISO-8601 duration in days and hours" {
        CatalogWindow.parse("P10D").interval(clock) shouldBe CatalogInterval(
            since = Instant.parse("2026-12-22T12:00:00Z"),
            until = Instant.parse("2027-01-01T12:00:00Z"),
        )
        CatalogWindow.parse("PT12H").interval(clock) shouldBe CatalogInterval(
            since = Instant.parse("2027-01-01T00:00:00Z"),
            until = Instant.parse("2027-01-01T12:00:00Z"),
        )
    }

    "resolves the window per read from the injected clock" {
        val window = CatalogWindow.parse("P3M")
        val mutableClock = MutableClock(Instant.parse("2027-01-01T12:00:00Z"))

        window.interval(mutableClock).until shouldBe Instant.parse("2027-01-01T12:00:00Z")
        mutableClock.now = Instant.parse("2027-02-15T08:00:00Z")

        window.interval(mutableClock) shouldBe CatalogInterval(
            since = Instant.parse("2026-11-15T08:00:00Z"),
            until = Instant.parse("2027-02-15T08:00:00Z"),
        )
    }

    "rejects invalid, zero and negative values with a clear message" {
        val invalidValues = listOf(
            "",
            "3 months",
            "P",
            "P3X",
            "P0M",
            "P0Y",
            "P0D",
            "PT0S",
            "P-3M",
            "-P3M",
            "PT-1H",
            "P1Y-2M",
            "P1YT2H",
        )

        for (raw in invalidValues) {
            val error = shouldThrow<IllegalArgumentException> { CatalogWindow.parse(raw) }
            error.message.orEmpty() shouldContain CatalogWindow.PROPERTY
        }
    }
})
