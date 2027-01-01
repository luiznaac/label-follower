package com.rafaelfo.labelfollower.integrations.spotify

import org.springframework.stereotype.Component

fun interface Sleeper {
    fun sleep(millis: Long)
}

@Component
class ThreadSleeper : Sleeper {
    override fun sleep(millis: Long) {
        if (millis > 0) {
            Thread.sleep(millis)
        }
    }
}
