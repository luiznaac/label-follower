package com.rafaelfo.labelfollower.integrations.spotify

import com.rafaelfo.labelfollower.usecases.error.UnauthenticatedException

class TokenEndpointRejectedException(
    val status: Int,
    val error: String?,
) : UnauthenticatedException() {
    val isInvalidGrant: Boolean
        get() = status == HTTP_BAD_REQUEST && error == INVALID_GRANT

    private companion object {
        const val HTTP_BAD_REQUEST = 400
        const val INVALID_GRANT = "invalid_grant"
    }
}
