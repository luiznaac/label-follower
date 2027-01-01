package com.rafaelfo.labelfollower.models

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

enum class ReleaseDatePrecision { DAY, MONTH, YEAR }

data class ReleaseDate(
    val raw: String,
    val precision: ReleaseDatePrecision,
) {

    val endOfPrecisionPeriodUtc: Instant
        get() = endDate().atStartOfDay(ZoneOffset.UTC).toInstant()

    private fun endDate(): LocalDate = when (precision) {
        ReleaseDatePrecision.DAY -> LocalDate.parse(raw)
        ReleaseDatePrecision.MONTH -> YearMonth.parse(raw).atEndOfMonth()
        ReleaseDatePrecision.YEAR -> LocalDate.parse("$raw-12-31")
    }

    companion object {
        private const val YEAR_LENGTH = 4
        private const val YEAR_MONTH_LENGTH = 7

        fun parse(raw: String): ReleaseDate {
            val precision = when (raw.length) {
                YEAR_LENGTH -> ReleaseDatePrecision.YEAR
                YEAR_MONTH_LENGTH -> ReleaseDatePrecision.MONTH
                else -> ReleaseDatePrecision.DAY
            }
            return ReleaseDate(raw, precision).also { it.endDate() }
        }
    }
}
