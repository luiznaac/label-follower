package com.rafaelfo.labelfollower.models

import java.time.Instant

data class CatalogInterval(
    val since: Instant,
    val until: Instant,
) {
    init {
        require(!since.isAfter(until)) { "Catalog interval must not start after it ends" }
    }

    fun contains(releaseDate: ReleaseDate): Boolean {
        val at = releaseDate.endOfPrecisionPeriodUtc
        return !at.isBefore(since) && at.isBefore(until)
    }
}
