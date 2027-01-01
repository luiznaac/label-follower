package com.rafaelfo.labelfollower.integrations.spotify

import com.rafaelfo.labelfollower.usecases.error.UnauthenticatedException

/**
 * Runs [call] with the current token; on a data-call 401 it forces one refresh through the
 * token owner and retries [call] exactly once, letting a second 401 surface.
 */
internal fun <T> withForcedRefreshOnUnauthorized(
    token: () -> String,
    refresh: (failedToken: String) -> String,
    call: (String) -> T,
): T {
    val current = token()
    return try {
        call(current)
    } catch (exception: UnauthenticatedException) {
        call(refresh(current))
    }
}
