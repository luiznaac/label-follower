package com.rafaelfo.labelfollower.integrations.spotify

import org.springframework.stereotype.Component
import java.util.Random

fun interface JitterSource {
    fun nextDelayMillis(upperBoundMillis: Long): Long
}

@Component
class RandomJitterSource : JitterSource {
    private val random = Random()

    override fun nextDelayMillis(upperBoundMillis: Long): Long =
        if (upperBoundMillis <= 0) 0 else random.nextLong(upperBoundMillis + 1)
}
