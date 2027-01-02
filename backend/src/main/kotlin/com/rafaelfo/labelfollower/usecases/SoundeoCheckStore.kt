package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.SoundeoConfig

interface SoundeoCheckStore {

    fun findConfig(): SoundeoConfig?

    fun saveConfig(config: SoundeoConfig): SoundeoConfig
}
