package com.rafaelfo.labelfollower.usecases.error

import com.rafaelfo.labelfollower.usecases.telemetry.TelemetryAttributes

object ErrorDetails {

    const val UNEXPECTED = "An unexpected error occurred."

    fun detailFor(code: String): String = when (code) {
        TelemetryAttributes.RESOURCE_NOT_FOUND -> "The requested resource was not found."
        TelemetryAttributes.INVALID_ARGUMENT -> "The request contains an invalid argument."
        TelemetryAttributes.UNAUTHENTICATED -> "Authentication is required."
        TelemetryAttributes.PERMISSION_DENIED -> "Permission to perform this action was denied."
        TelemetryAttributes.INSUFFICIENT_SCOPE ->
            "The Spotify authorization is missing the required playlist read scopes."
        TelemetryAttributes.CONFLICT -> "The request conflicts with the current state of the resource."
        TelemetryAttributes.UPSTREAM_ERROR -> "The upstream service failed to respond."
        TelemetryAttributes.UPSTREAM_INVALID_PAYLOAD -> "The upstream service returned an invalid payload."
        TelemetryAttributes.PARTIAL_FAILURE -> "Some labels failed to consolidate."
        else -> "The request could not be processed."
    }
}
