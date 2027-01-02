package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.SoundeoRunResult
import com.rafaelfo.labelfollower.usecases.telemetry.MetricCatalog
import com.rafaelfo.labelfollower.usecases.telemetry.TelemetryAttributes
import com.rafaelfo.labelfollower.usecases.telemetry.event
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.api.metrics.Meter
import org.slf4j.Logger
import org.slf4j.LoggerFactory

/**
 * The `soundeo.tracks.classified` counter and the completed-run event. Each outcome count is
 * recorded under the bounded `soundeo.outcome` attribute, and the run event carries the three
 * counts as attributes. `docs/observability.md` §5 (Business metrics).
 */
class SoundeoCheckTelemetry(
    meter: Meter,
    private val log: Logger = LoggerFactory.getLogger(SoundeoCheckTelemetry::class.java),
) {

    private val outcomes = meter.counterBuilder(MetricCatalog.SOUNDEO_TRACKS_CLASSIFIED)
        .setDescription("Number of Soundeo check tracks classified")
        .setUnit(MetricCatalog.EVENTS)
        .build()

    fun recordCompleted(result: SoundeoRunResult) {
        recordOutcome(result.counts.inSoundeo, TelemetryAttributes.SOUNDEO_OUTCOME_IN_SOUNDEO)
        recordOutcome(result.counts.notInSoundeo, TelemetryAttributes.SOUNDEO_OUTCOME_NOT_IN_SOUNDEO)
        recordOutcome(result.counts.unresolved, TelemetryAttributes.SOUNDEO_OUTCOME_UNRESOLVED)
        log.event(
            TelemetryAttributes.SOUNDEO_CHECK_COMPLETED,
            TelemetryAttributes.SOUNDEO_IN_SOUNDEO_COUNT to result.counts.inSoundeo,
            TelemetryAttributes.SOUNDEO_NOT_IN_SOUNDEO_COUNT to result.counts.notInSoundeo,
            TelemetryAttributes.SOUNDEO_UNRESOLVED_COUNT to result.counts.unresolved,
        )
    }

    private fun recordOutcome(count: Int, outcome: String) {
        if (count <= 0) return
        outcomes.add(
            count.toLong(),
            Attributes.of(AttributeKey.stringKey(TelemetryAttributes.SOUNDEO_OUTCOME), outcome),
        )
    }
}
