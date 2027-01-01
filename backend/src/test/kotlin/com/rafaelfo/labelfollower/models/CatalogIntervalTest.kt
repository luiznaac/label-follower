package com.rafaelfo.labelfollower.models

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import java.time.Instant
import java.time.format.DateTimeParseException

class CatalogIntervalTest : StringSpec({

    fun interval(since: String, until: String) =
        CatalogInterval(Instant.parse(since), Instant.parse(until))

    "day precision release is compared at its date midnight UTC" {
        val day = ReleaseDate.parse("2021-11-01")

        day.precision shouldBe ReleaseDatePrecision.DAY
        day.endOfPrecisionPeriodUtc shouldBe Instant.parse("2021-11-01T00:00:00Z")
        interval("2021-11-01T00:00:00Z", "2021-12-01T00:00:00Z").contains(day) shouldBe true
        interval("2021-10-01T00:00:00Z", "2021-11-01T00:00:00Z").contains(day) shouldBe false
    }

    "month precision release is normalized to the end of its month" {
        val month = ReleaseDate.parse("2021-11")

        month.precision shouldBe ReleaseDatePrecision.MONTH
        month.endOfPrecisionPeriodUtc shouldBe Instant.parse("2021-11-30T00:00:00Z")
        interval("2021-11-30T00:00:00Z", "2021-12-31T00:00:00Z").contains(month) shouldBe true
        interval("2021-10-31T00:00:00Z", "2021-11-30T00:00:00Z").contains(month) shouldBe false
    }

    "year precision release is normalized to December 31" {
        val year = ReleaseDate.parse("2021")

        year.precision shouldBe ReleaseDatePrecision.YEAR
        year.endOfPrecisionPeriodUtc shouldBe Instant.parse("2021-12-31T00:00:00Z")
        interval("2021-12-31T00:00:00Z", "2022-12-31T00:00:00Z").contains(year) shouldBe true
        interval("2020-12-31T00:00:00Z", "2021-12-31T00:00:00Z").contains(year) shouldBe false
    }

    "precision-normalized releases land in exactly one adjacent half-open window" {
        val boundary = Instant.parse("2021-12-31T00:00:00Z")
        val before = interval("2021-01-01T00:00:00Z", "2021-12-31T00:00:00Z")
        val after = interval("2021-12-31T00:00:00Z", "2022-01-01T00:00:00Z")

        for (releaseDate in listOf(
            ReleaseDate.parse("2021-12-31"),
            ReleaseDate.parse("2021-12"),
            ReleaseDate.parse("2021"),
        )) {
            listOf(before, after).count { it.contains(releaseDate) } shouldBe 1
            after.contains(releaseDate) shouldBe true
        }
        before.contains(ReleaseDate.parse("2021-12-30")) shouldBe true
        boundary.toString() shouldBe "2021-12-31T00:00:00Z"
    }

    "parses and rejects malformed release dates" {
        shouldThrow<DateTimeParseException> { ReleaseDate.parse("not-a-date") }
        shouldThrow<DateTimeParseException> { ReleaseDate.parse("2021-13") }
    }
})
