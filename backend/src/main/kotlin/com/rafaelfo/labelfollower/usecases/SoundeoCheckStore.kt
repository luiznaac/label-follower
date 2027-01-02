package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.SoundeoConfig
import com.rafaelfo.labelfollower.models.SoundeoRun
import com.rafaelfo.labelfollower.models.SoundeoRunSnapshot
import com.rafaelfo.labelfollower.models.SoundeoTrackOutcome

interface SoundeoCheckStore {

    fun findConfig(): SoundeoConfig?

    fun saveConfig(config: SoundeoConfig): SoundeoConfig

    fun findOpenRun(): SoundeoRun?

    fun isClaimLive(run: SoundeoRun): Boolean

    fun claim(runId: Int): Boolean

    fun releaseClaim(runId: Int)

    fun createRun(): SoundeoRun

    fun recordOutcome(runId: Int, outcome: SoundeoTrackOutcome)

    fun markRunComplete(runId: Int)

    fun markRunFailed(runId: Int)

    fun getRunOutcomes(runId: Int): List<SoundeoTrackOutcome>

    fun findLatestRun(): SoundeoRunSnapshot?
}
