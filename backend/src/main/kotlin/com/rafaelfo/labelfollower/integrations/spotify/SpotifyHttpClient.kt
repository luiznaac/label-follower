package com.rafaelfo.labelfollower.integrations.spotify

import com.rafaelfo.labelfollower.integrations.httputils.RafaHttp
import com.rafaelfo.labelfollower.integrations.httputils.sharedJsonMapper
import com.rafaelfo.labelfollower.usecases.error.PermissionDeniedException
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import com.rafaelfo.labelfollower.usecases.error.UnauthenticatedException
import com.rafaelfo.labelfollower.usecases.error.UpstreamErrorException
import okhttp3.Response
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import java.io.IOException
import java.time.Clock

@Component
class SpotifyHttpClient(
    private val rafaHttp: RafaHttp,
    private val clock: Clock,
    private val sleeper: Sleeper,
    private val jitter: JitterSource,
) {

    fun get(
        url: String,
        path: String,
        headers: Map<String, String>,
        queryParameters: Map<String, String> = emptyMap(),
        retryable: Boolean = true,
        notFoundIsResourceNotFound: Boolean = false,
    ): Response = execute(
        retryable = retryable,
        notFoundIsResourceNotFound = notFoundIsResourceNotFound,
    ) {
        rafaHttp.get(url, path, headers, queryParameters)
    }

    fun post(
        url: String,
        formBody: Map<String, String> = emptyMap(),
        body: Map<String, Any?> = emptyMap(),
        headers: Map<String, String>,
        tokenRequest: Boolean = false,
        notFoundIsResourceNotFound: Boolean = false,
    ): Response = execute(
        retryable = false,
        tokenRequest = tokenRequest,
        notFoundIsResourceNotFound = notFoundIsResourceNotFound,
    ) {
        rafaHttp.post(url, formBody, body, headers)
    }

    fun delete(
        url: String,
        path: String,
        headers: Map<String, String>,
        body: Map<String, Any?>,
    ): Response = execute(retryable = false) {
        rafaHttp.delete(url, path, headers, body)
    }

    private fun execute(
        retryable: Boolean,
        tokenRequest: Boolean = false,
        notFoundIsResourceNotFound: Boolean = false,
        call: () -> Response,
    ): Response {
        val waitBudget = WaitBudget(clock, sleeper)
        for (attempt in 1..MAX_ATTEMPTS) {
            val response = send(call, retryable, attempt, waitBudget) ?: continue
            if (response.isSuccessful) {
                return response
            }
            if (response.code == HTTP_TOO_MANY_REQUESTS && !tokenRequest) {
                if (retryRateLimited(response, retryable, attempt, waitBudget)) {
                    continue
                }
                throw UpstreamErrorException()
            }
            if (response.code in SERVER_ERROR_RANGE) {
                val canRetry = retryable && attempt < MAX_ATTEMPTS
                val quotaExceeded = if (canRetry) response.readsQuotaExceeded() else false
                response.close()
                if (canRetry && !quotaExceeded) {
                    waitForBackoff(attempt, waitBudget)
                    continue
                }
                throw UpstreamErrorException()
            }
            val status = response.code
            val tokenError = if (tokenRequest && status in CLIENT_ERROR_RANGE) {
                response.readsTokenError()
            } else {
                null
            }
            response.close()
            when {
                status == HTTP_NOT_FOUND &&
                    notFoundIsResourceNotFound &&
                    !tokenRequest -> throw ResourceNotFoundException()
                status == HTTP_FORBIDDEN && !tokenRequest -> throw PermissionDeniedException()
                tokenRequest && status in CLIENT_ERROR_RANGE -> throw TokenEndpointRejectedException(
                    status = status,
                    error = tokenError,
                )
                status == HTTP_UNAUTHORIZED -> throw UnauthenticatedException()
                else -> throw UpstreamErrorException()
            }
        }
        throw UpstreamErrorException()
    }

    private fun send(
        call: () -> Response,
        retryable: Boolean,
        attempt: Int,
        waitBudget: WaitBudget,
    ): Response? = try {
        call()
    } catch (exception: IOException) {
        if (!retryable || attempt == MAX_ATTEMPTS) {
            throw UpstreamErrorException(exception)
        }
        waitForBackoff(attempt, waitBudget, exception)
        null
    }

    private fun retryRateLimited(
        response: Response,
        retryable: Boolean,
        attempt: Int,
        waitBudget: WaitBudget,
    ): Boolean {
        val quotaExceeded = response.readsQuotaExceeded()
        val retryAfterSeconds = response.header(RETRY_AFTER_HEADER)?.trim()?.toLongOrNull()
        response.close()
        val delayMillis = retryDelayMillis(retryable, quotaExceeded, retryAfterSeconds, attempt)
            ?: return false
        return waitBudget.sleepWithinBudget(delayMillis)
    }

    private fun retryDelayMillis(
        retryable: Boolean,
        quotaExceeded: Boolean,
        retryAfterSeconds: Long?,
        attempt: Int,
    ): Long? {
        if (!retryable || quotaExceeded || attempt >= MAX_ATTEMPTS) {
            return null
        }
        if (retryAfterSeconds == null || retryAfterSeconds !in 0..MAX_RETRY_AFTER_SECONDS) {
            return null
        }
        return retryAfterSeconds * MILLIS_PER_SECOND
    }

    private fun waitForBackoff(
        attempt: Int,
        waitBudget: WaitBudget,
        cause: IOException? = null,
    ) {
        val delayMillis = jitter.nextDelayMillis(backoffCapMillis(attempt))
        if (!waitBudget.sleepWithinBudget(delayMillis)) {
            throw UpstreamErrorException(cause)
        }
    }

    private fun backoffCapMillis(attempt: Int): Long =
        minOf(BASE_BACKOFF_MILLIS shl (attempt - 1), MAX_BACKOFF_MILLIS)

    private fun Response.readsQuotaExceeded(): Boolean {
        val payload = readPayload() ?: return false
        return try {
            sharedJsonMapper.readValue(payload, SpotifyErrorEnvelope::class.java)
                .error?.reason == QUOTA_EXCEEDED_REASON
        } catch (expected: JacksonException) {
            false
        }
    }

    private fun Response.readsTokenError(): String? {
        val payload = readPayload() ?: return null
        return try {
            sharedJsonMapper.readValue(payload, TokenErrorEnvelope::class.java).error
        } catch (expected: JacksonException) {
            null
        }
    }

    private fun Response.readPayload(): String? = try {
        body.string()
    } catch (expected: IOException) {
        null
    }

    companion object {
        private const val MAX_ATTEMPTS = 3
        private const val BASE_BACKOFF_MILLIS = 250L
        private const val MAX_BACKOFF_MILLIS = 1_000L
        private const val MAX_RETRY_AFTER_SECONDS = 5L
        private const val MILLIS_PER_SECOND = 1_000L
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND = 404
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private const val RETRY_AFTER_HEADER = "Retry-After"
        private const val QUOTA_EXCEEDED_REASON = "QUOTA_EXCEEDED"
        private val CLIENT_ERROR_RANGE = 400..499
        private val SERVER_ERROR_RANGE = 500..599
    }
}

private class WaitBudget(
    private val clock: Clock,
    private val sleeper: Sleeper,
) {
    private var addedWaitMillis = 0L

    fun sleepWithinBudget(delayMillis: Long): Boolean {
        if (addedWaitMillis + delayMillis > MAX_ADDED_WAIT_MILLIS) {
            return false
        }
        val startedAtMillis = clock.millis()
        sleeper.sleep(delayMillis)
        addedWaitMillis += clock.millis() - startedAtMillis
        return true
    }
}

private const val MAX_ADDED_WAIT_MILLIS = 10_000L

private data class SpotifyErrorEnvelope(val error: SpotifyError? = null)

private data class SpotifyError(val reason: String? = null)

private data class TokenErrorEnvelope(val error: String? = null)
