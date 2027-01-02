package com.rafaelfo.labelfollower.usecases

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.rafaelfo.labelfollower.models.SoundeoOutcome
import com.rafaelfo.labelfollower.models.SoundeoRunCounts
import com.rafaelfo.labelfollower.models.SoundeoRunResult
import com.rafaelfo.labelfollower.models.SoundeoRunStatus
import com.rafaelfo.labelfollower.models.SoundeoTrackOutcome
import com.rafaelfo.labelfollower.usecases.telemetry.MetricCatalog
import com.rafaelfo.labelfollower.usecases.telemetry.TelemetryAttributes
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.maps.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.metrics.SdkMeterProvider
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricReader
import org.slf4j.LoggerFactory

class SoundeoCheckTelemetryTest : StringSpec({

    lateinit var reader: InMemoryMetricReader
    lateinit var telemetry: SoundeoCheckTelemetry
    lateinit var logger: Logger
    lateinit var events: ListAppender<ILoggingEvent>

    beforeTest {
        val metricReader = InMemoryMetricReader.create()
        reader = metricReader
        val sdk = OpenTelemetrySdk.builder()
            .setMeterProvider(SdkMeterProvider.builder().registerMetricReader(metricReader).build())
            .build()
        telemetry = SoundeoCheckTelemetry(sdk.getMeter("test-service"))

        val context = LoggerFactory.getILoggerFactory() as LoggerContext
        logger = context.getLogger(SoundeoCheckTelemetry::class.java)
        events = ListAppender()
        events.context = context
        events.start()
        logger.addAppender(events)
    }

    afterTest {
        logger.detachAppender(events)
    }

    "records one counter increment per non-zero outcome with the bounded outcome attribute" {
        telemetry.recordCompleted(
            SoundeoRunResult(
                id = 1,
                status = SoundeoRunStatus.COMPLETE,
                counts = SoundeoRunCounts(inSoundeo = 2, notInSoundeo = 1, unresolved = 0),
                outcomes = emptyList(),
            ),
        )

        val metric = reader.collectAllMetrics()
            .single { it.name == MetricCatalog.SOUNDEO_TRACKS_CLASSIFIED }

        metric.unit shouldBe MetricCatalog.EVENTS
        val outcomeKey = AttributeKey.stringKey(TelemetryAttributes.SOUNDEO_OUTCOME)
        val points = metric.longSumData.points
        points.sumOf { it.value } shouldBe 3L
        points.associate { it.attributes.get(outcomeKey) to it.value } shouldContainExactly mapOf(
            TelemetryAttributes.SOUNDEO_OUTCOME_IN_SOUNDEO to 2L,
            TelemetryAttributes.SOUNDEO_OUTCOME_NOT_IN_SOUNDEO to 1L,
        )
    }

    "logs one completed event with the three outcome counts as attributes" {
        telemetry.recordCompleted(
            SoundeoRunResult(
                id = 7,
                status = SoundeoRunStatus.COMPLETE,
                counts = SoundeoRunCounts(inSoundeo = 2, notInSoundeo = 1, unresolved = 3),
                outcomes = listOf(
                    SoundeoTrackOutcome(
                        spotifyId = "track",
                        name = "Track",
                        artists = listOf("Artist"),
                        outcome = SoundeoOutcome.UNRESOLVED,
                        soundeoUrl = null,
                        reason = "unparseable_page",
                    ),
                ),
            ),
        )

        val event = events.list.single()
        event.message shouldBe TelemetryAttributes.SOUNDEO_CHECK_COMPLETED
        event.mdcPropertyMap[TelemetryAttributes.EVENT_NAME] shouldBe
            TelemetryAttributes.SOUNDEO_CHECK_COMPLETED
        event.mdcPropertyMap[TelemetryAttributes.SOUNDEO_IN_SOUNDEO_COUNT] shouldBe "2"
        event.mdcPropertyMap[TelemetryAttributes.SOUNDEO_NOT_IN_SOUNDEO_COUNT] shouldBe "1"
        event.mdcPropertyMap[TelemetryAttributes.SOUNDEO_UNRESOLVED_COUNT] shouldBe "3"
    }
})
