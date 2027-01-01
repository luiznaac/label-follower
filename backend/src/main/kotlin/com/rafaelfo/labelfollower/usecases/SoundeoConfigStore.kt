package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.SoundeoConfig

interface SoundeoConfigStore {

    fun find(): SoundeoConfig?

    fun save(config: SoundeoConfig)
}
