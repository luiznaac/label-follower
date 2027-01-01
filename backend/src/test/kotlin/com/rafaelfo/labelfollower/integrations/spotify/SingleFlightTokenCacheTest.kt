package com.rafaelfo.labelfollower.integrations.spotify

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.rafaelfo.labelfollower.usecases.telemetry.TelemetryAttributes
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class SingleFlightTokenCacheTest : StringSpec({

    "reuses a cached token with more than sixty seconds remaining" {
        val clock = MutableClock(Instant.parse("2026-01-01T00:00:00Z"))
        val cache = SingleFlightTokenCache(clock, logger("cache-reuse"))
        val refreshes = AtomicInteger()
        val provider = {
            refreshes.incrementAndGet()
            TokenGrant(accessToken = "token-1", expiresInSeconds = 3600)
        }

        cache.getToken(provider) shouldBe "token-1"
        clock.advanceSeconds(3539)

        cache.getToken(provider) shouldBe "token-1"
        refreshes.get() shouldBe 1
    }

    "refreshes when sixty seconds or fewer remain" {
        val clock = MutableClock(Instant.parse("2026-01-01T00:00:00Z"))
        val cache = SingleFlightTokenCache(clock, logger("cache-skew"))
        val refreshes = AtomicInteger()
        val provider = {
            val attempt = refreshes.incrementAndGet()
            TokenGrant(accessToken = "token-$attempt", expiresInSeconds = 3600)
        }

        cache.getToken(provider) shouldBe "token-1"
        clock.advanceSeconds(3540)

        cache.getToken(provider) shouldBe "token-2"
        refreshes.get() shouldBe 2
    }

    "shares one refresh across concurrent callers" {
        val clock = MutableClock(Instant.parse("2026-01-01T00:00:00Z"))
        val cache = SingleFlightTokenCache(clock, logger("cache-concurrent"))
        val refreshes = AtomicInteger()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)

        try {
            val first = executor.submit<String> {
                cache.getToken {
                    refreshes.incrementAndGet()
                    entered.countDown()
                    release.await(5, TimeUnit.SECONDS)
                    TokenGrant(accessToken = "shared-token", expiresInSeconds = 3600)
                }
            }
            entered.await(5, TimeUnit.SECONDS)
            val second = executor.submit<String> {
                cache.getToken {
                    refreshes.incrementAndGet()
                    TokenGrant(accessToken = "second-token", expiresInSeconds = 3600)
                }
            }
            release.countDown()

            first.get(5, TimeUnit.SECONDS) shouldBe "shared-token"
            second.get(5, TimeUnit.SECONDS) shouldBe "shared-token"
            refreshes.get() shouldBe 1
        } finally {
            executor.shutdownNow()
        }
    }

    "emits the refresh event only after the token request succeeds" {
        val log = logger("cache-log-after-success")
        val events = attach(log)
        val clock = MutableClock(Instant.parse("2026-01-01T00:00:00Z"))
        val cache = SingleFlightTokenCache(clock, log)

        try {
            var emittedDuringRequest = -1
            cache.getToken {
                emittedDuringRequest = events.list.size
                TokenGrant(accessToken = "token-1", expiresInSeconds = 3600)
            }

            emittedDuringRequest shouldBe 0
            events.list.single().level shouldBe Level.DEBUG
            events.list.single().message shouldBe TelemetryAttributes.AUTH_TOKEN_REFRESHED
            events.list.single().mdcPropertyMap[TelemetryAttributes.AUTH_REASON] shouldBe "missing"
        } finally {
            log.detachAppender(events)
        }
    }

    "does not cache an access token or emit a refresh event when the token request fails" {
        val log = logger("cache-failure")
        val events = attach(log)
        val clock = MutableClock(Instant.parse("2026-01-01T00:00:00Z"))
        val cache = SingleFlightTokenCache(clock, log)

        try {
            shouldThrow<IllegalStateException> {
                cache.getToken { error("token endpoint down") }
            }
            events.list.shouldBeEmpty()

            cache.getToken { TokenGrant(accessToken = "token-after-recovery", expiresInSeconds = 3600) } shouldBe
                "token-after-recovery"
            events.list.size shouldBe 1
        } finally {
            log.detachAppender(events)
        }
    }

    "force-refreshes a failed token and reuses a token another caller already rotated" {
        val clock = MutableClock(Instant.parse("2026-01-01T00:00:00Z"))
        val cache = SingleFlightTokenCache(clock, logger("cache-forced"))
        val refreshes = AtomicInteger()
        val initial = {
            val attempt = refreshes.incrementAndGet()
            TokenGrant(accessToken = "token-$attempt", expiresInSeconds = 3600)
        }
        cache.getToken(initial) shouldBe "token-1"

        cache.refreshToken(failedToken = "token-1", provider = initial) shouldBe "token-2"
        cache.refreshToken(failedToken = "token-1", provider = initial) shouldBe "token-2"
        refreshes.get() shouldBe 2
    }

    "shares one forced refresh across concurrent callers that failed the same token" {
        val clock = MutableClock(Instant.parse("2026-01-01T00:00:00Z"))
        val cache = SingleFlightTokenCache(clock, logger("cache-forced-concurrent"))
        val refreshes = AtomicInteger()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        cache.seed(TokenGrant(accessToken = "token-1", expiresInSeconds = 3600))

        try {
            val first = executor.submit<String> {
                cache.refreshToken("token-1") {
                    refreshes.incrementAndGet()
                    entered.countDown()
                    release.await(5, TimeUnit.SECONDS)
                    TokenGrant(accessToken = "token-2", expiresInSeconds = 3600)
                }
            }
            entered.await(5, TimeUnit.SECONDS)
            val second = executor.submit<String> {
                cache.refreshToken("token-1") {
                    refreshes.incrementAndGet()
                    TokenGrant(accessToken = "token-3", expiresInSeconds = 3600)
                }
            }
            release.countDown()

            first.get(5, TimeUnit.SECONDS) shouldBe "token-2"
            second.get(5, TimeUnit.SECONDS) shouldBe "token-2"
            refreshes.get() shouldBe 1
        } finally {
            executor.shutdownNow()
        }
    }
})

private class MutableClock(private var now: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = this
    override fun instant(): Instant = now
    fun advanceSeconds(seconds: Long) {
        now = now.plusSeconds(seconds)
    }
}

private fun logger(name: String): Logger {
    val context = LoggerFactory.getILoggerFactory() as LoggerContext
    return context.getLogger(name).also { it.level = Level.DEBUG }
}

private fun attach(logger: Logger): ListAppender<ILoggingEvent> {
    val context = LoggerFactory.getILoggerFactory() as LoggerContext
    return ListAppender<ILoggingEvent>().also {
        it.context = context
        it.start()
        logger.addAppender(it)
    }
}
