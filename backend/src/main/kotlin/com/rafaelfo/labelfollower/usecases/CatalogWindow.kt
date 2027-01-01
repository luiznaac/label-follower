package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.CatalogInterval
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.Period
import java.time.ZoneOffset
import java.time.format.DateTimeParseException

/**
 * The configured rolling catalog window (`catalog.window.rolling`). ISO-8601 calendar
 * years/months parse as a [Period] and days/time as a [Duration]; the interval is resolved per
 * read from the injected clock as `[now − rolling, now)`.
 */
sealed class CatalogWindow {

    abstract fun shift(now: Instant): Instant

    fun interval(clock: Clock): CatalogInterval {
        val until = clock.instant()
        return CatalogInterval(since = shift(until), until = until)
    }

    private data class CalendarPeriodWindow(val period: Period) : CatalogWindow() {
        override fun shift(now: Instant): Instant =
            now.atZone(ZoneOffset.UTC).minus(period).toInstant()
    }

    private data class ExactDurationWindow(val duration: Duration) : CatalogWindow() {
        override fun shift(now: Instant): Instant = now.minus(duration)
    }

    companion object {
        const val PROPERTY = "catalog.window.rolling"
        const val DEFAULT = "P3M"

        fun parse(raw: String): CatalogWindow {
            val value = raw.trim()
            if (!value.startsWith("P")) {
                throw invalid(raw)
            }
            return try {
                if (isCalendarValue(value)) {
                    CalendarPeriodWindow(positive(Period.parse(value), raw))
                } else {
                    ExactDurationWindow(positive(Duration.parse(value), raw))
                }
            } catch (exception: DateTimeParseException) {
                throw invalid(raw, exception)
            }
        }

        private fun isCalendarValue(value: String): Boolean {
            val datePart = value.substringBefore('T')
            return datePart.any { it == 'Y' || it == 'M' || it == 'W' }
        }

        private fun positive(period: Period, raw: String): Period {
            val zero = period.years == 0 && period.months == 0 && period.days == 0
            val negative = period.years < 0 || period.months < 0 || period.days < 0
            if (zero || negative) {
                throw invalid(raw)
            }
            return period
        }

        private fun positive(duration: Duration, raw: String): Duration {
            if (duration.isZero || duration.isNegative) {
                throw invalid(raw)
            }
            return duration
        }

        private fun invalid(raw: String, cause: Throwable? = null): IllegalArgumentException =
            IllegalArgumentException(
                "$PROPERTY must be a positive ISO-8601 period or duration (e.g. $DEFAULT): '$raw'",
                cause,
            )
    }
}
