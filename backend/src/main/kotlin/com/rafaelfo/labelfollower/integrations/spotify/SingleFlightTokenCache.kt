package com.rafaelfo.labelfollower.integrations.spotify

import com.rafaelfo.labelfollower.usecases.telemetry.EventLevel
import com.rafaelfo.labelfollower.usecases.telemetry.TelemetryAttributes
import com.rafaelfo.labelfollower.usecases.telemetry.event
import org.slf4j.Logger
import java.time.Clock
import java.time.Instant
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

data class TokenGrant(
    val accessToken: String,
    val expiresInSeconds: Long,
)

/**
 * Per-process single-flight token cache shared by the client-credentials and user-token flows:
 * a mutex guards check-and-refresh with a double-check, a token is reused only while more than
 * 60 seconds remain, and the refresh event is emitted only after the token request succeeds.
 */
class SingleFlightTokenCache(
    private val clock: Clock,
    private val log: Logger,
) {

    private val lock = ReentrantLock()

    @Volatile
    private var cached: CachedToken? = null

    fun getToken(provider: () -> TokenGrant): String {
        usableToken()?.let { return it }
        return lock.withLock {
            usableToken() ?: refreshLocked(reason = refreshReason(), provider = provider)
        }
    }

    fun refreshToken(failedToken: String, provider: () -> TokenGrant): String = lock.withLock {
        val current = cached
        if (current != null && current.accessToken != failedToken && isUsable(current)) {
            current.accessToken
        } else {
            refreshLocked(reason = FORCED_REASON, provider = provider)
        }
    }

    fun seed(grant: TokenGrant) {
        lock.withLock {
            publish(grant)
        }
    }

    fun clear() {
        lock.withLock {
            cached = null
        }
    }

    private fun usableToken(): String? = cached?.takeIf(::isUsable)?.accessToken

    private fun isUsable(token: CachedToken): Boolean =
        token.expiresAt.isAfter(clock.instant().plusSeconds(EXPIRY_SKEW_SECONDS))

    private fun refreshReason(): String = if (cached == null) MISSING_REASON else EXPIRED_REASON

    private fun refreshLocked(reason: String, provider: () -> TokenGrant): String {
        val grant = provider()
        publish(grant)
        log.event(
            TelemetryAttributes.AUTH_TOKEN_REFRESHED,
            TelemetryAttributes.AUTH_REASON to reason,
            level = EventLevel.DEBUG,
        )
        return grant.accessToken
    }

    private fun publish(grant: TokenGrant) {
        cached = CachedToken(
            accessToken = grant.accessToken,
            expiresAt = clock.instant().plusSeconds(grant.expiresInSeconds),
        )
    }

    private data class CachedToken(
        val accessToken: String,
        val expiresAt: Instant,
    )

    private companion object {
        const val EXPIRY_SKEW_SECONDS = 60L
        const val MISSING_REASON = "missing"
        const val EXPIRED_REASON = "expired"
        const val FORCED_REASON = "forced"
    }
}
