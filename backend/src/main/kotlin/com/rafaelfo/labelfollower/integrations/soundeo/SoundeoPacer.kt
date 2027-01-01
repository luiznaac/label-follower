package com.rafaelfo.labelfollower.integrations.soundeo

import org.springframework.stereotype.Component

fun interface SoundeoPacer {
    fun pause(millis: Long)
}

@Component
class ThreadSoundeoPacer : SoundeoPacer {
    override fun pause(millis: Long) {
        if (millis > 0) {
            Thread.sleep(millis)
        }
    }
}
