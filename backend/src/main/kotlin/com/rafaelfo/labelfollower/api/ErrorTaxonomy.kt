package com.rafaelfo.labelfollower.api

import com.rafaelfo.labelfollower.usecases.error.ConflictException
import com.rafaelfo.labelfollower.usecases.error.DomainException
import com.rafaelfo.labelfollower.usecases.error.InvalidArgumentException
import com.rafaelfo.labelfollower.usecases.error.PartialFailureException
import com.rafaelfo.labelfollower.usecases.error.PermissionDeniedException
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import com.rafaelfo.labelfollower.usecases.error.UnauthenticatedException
import com.rafaelfo.labelfollower.usecases.error.UpstreamErrorException
import com.rafaelfo.labelfollower.usecases.error.UpstreamInvalidPayloadException
import com.rafaelfo.labelfollower.usecases.telemetry.TelemetryAttributes
import org.springframework.http.HttpStatus

data class ProblemDescriptor(
    val status: Int,
    val title: String,
    val detail: String,
    val code: String,
)

/**
 * Maps the bounded failure vocabulary onto the ProblemDetails response shape: per-class English
 * title and stable detail, plus the status-driven code map for framework rejections.
 */
object ErrorTaxonomy {

    fun describe(exception: DomainException): ProblemDescriptor = when (exception) {
        is ResourceNotFoundException -> ProblemDescriptor(
            status = HttpStatus.NOT_FOUND.value(),
            title = "Resource Not Found",
            detail = detailFor(TelemetryAttributes.RESOURCE_NOT_FOUND),
            code = exception.code,
        )
        is InvalidArgumentException -> ProblemDescriptor(
            status = HttpStatus.BAD_REQUEST.value(),
            title = "Invalid Argument",
            detail = detailFor(TelemetryAttributes.INVALID_ARGUMENT),
            code = exception.code,
        )
        is UnauthenticatedException -> ProblemDescriptor(
            status = HttpStatus.UNAUTHORIZED.value(),
            title = "Unauthenticated",
            detail = detailFor(TelemetryAttributes.UNAUTHENTICATED),
            code = exception.code,
        )
        is PermissionDeniedException -> ProblemDescriptor(
            status = HttpStatus.FORBIDDEN.value(),
            title = "Permission Denied",
            detail = detailFor(TelemetryAttributes.PERMISSION_DENIED),
            code = exception.code,
        )
        is ConflictException -> ProblemDescriptor(
            status = HttpStatus.CONFLICT.value(),
            title = "Conflict",
            detail = detailFor(TelemetryAttributes.CONFLICT),
            code = exception.code,
        )
        is UpstreamErrorException -> ProblemDescriptor(
            status = HttpStatus.BAD_GATEWAY.value(),
            title = "Upstream Error",
            detail = detailFor(TelemetryAttributes.UPSTREAM_ERROR),
            code = exception.code,
        )
        is UpstreamInvalidPayloadException -> ProblemDescriptor(
            status = HttpStatus.BAD_GATEWAY.value(),
            title = "Upstream Invalid Payload",
            detail = detailFor(TelemetryAttributes.UPSTREAM_INVALID_PAYLOAD),
            code = exception.code,
        )
        is PartialFailureException -> ProblemDescriptor(
            status = HttpStatus.BAD_GATEWAY.value(),
            title = "Partial Failure",
            detail = detailFor(TelemetryAttributes.PARTIAL_FAILURE),
            code = exception.code,
        )
    }

    fun forStatus(status: Int): ProblemDescriptor {
        val code = TelemetryAttributes.errorCodeFor(status)
        val title = HttpStatus.resolve(status)?.reasonPhrase ?: "Error"
        return ProblemDescriptor(
            status = status,
            title = title,
            detail = detailFor(code),
            code = code,
        )
    }

    fun unexpected(): ProblemDescriptor = ProblemDescriptor(
        status = HttpStatus.INTERNAL_SERVER_ERROR.value(),
        title = "Internal Server Error",
        detail = "An unexpected error occurred.",
        code = TelemetryAttributes.DOMAIN_ERROR,
    )

    private fun detailFor(code: String): String = when (code) {
        TelemetryAttributes.RESOURCE_NOT_FOUND -> "The requested resource was not found."
        TelemetryAttributes.INVALID_ARGUMENT -> "The request contains an invalid argument."
        TelemetryAttributes.UNAUTHENTICATED -> "Authentication is required."
        TelemetryAttributes.PERMISSION_DENIED -> "Permission to perform this action was denied."
        TelemetryAttributes.CONFLICT -> "The request conflicts with the current state of the resource."
        TelemetryAttributes.UPSTREAM_ERROR -> "The upstream service failed to respond."
        TelemetryAttributes.UPSTREAM_INVALID_PAYLOAD -> "The upstream service returned an invalid payload."
        TelemetryAttributes.PARTIAL_FAILURE -> "Some items failed to complete."
        else -> "The request could not be processed."
    }
}
