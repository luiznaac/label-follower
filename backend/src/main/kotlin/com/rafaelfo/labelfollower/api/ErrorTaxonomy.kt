package com.rafaelfo.labelfollower.api

import com.rafaelfo.labelfollower.usecases.error.ConflictException
import com.rafaelfo.labelfollower.usecases.error.DomainException
import com.rafaelfo.labelfollower.usecases.error.ErrorDetails
import com.rafaelfo.labelfollower.usecases.error.InsufficientScopeException
import com.rafaelfo.labelfollower.usecases.error.InvalidArgumentException
import com.rafaelfo.labelfollower.usecases.error.PartialFailureException
import com.rafaelfo.labelfollower.usecases.error.PermissionDeniedException
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import com.rafaelfo.labelfollower.usecases.error.SoundeoNotConfiguredException
import com.rafaelfo.labelfollower.usecases.error.SoundeoUnavailableException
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
 * Maps the bounded failure vocabulary onto the ProblemDetail response shape: per-class English
 * title and stable detail, plus the status-driven code map for framework rejections.
 */
object ErrorTaxonomy {

    fun describe(exception: DomainException): ProblemDescriptor = when (exception) {
        is ResourceNotFoundException -> ProblemDescriptor(
            status = HttpStatus.NOT_FOUND.value(),
            title = "Resource Not Found",
            detail = ErrorDetails.detailFor(TelemetryAttributes.RESOURCE_NOT_FOUND),
            code = exception.code,
        )
        is InvalidArgumentException -> ProblemDescriptor(
            status = HttpStatus.BAD_REQUEST.value(),
            title = "Invalid Argument",
            detail = ErrorDetails.detailFor(TelemetryAttributes.INVALID_ARGUMENT),
            code = exception.code,
        )
        is UnauthenticatedException -> ProblemDescriptor(
            status = HttpStatus.UNAUTHORIZED.value(),
            title = "Unauthenticated",
            detail = ErrorDetails.detailFor(TelemetryAttributes.UNAUTHENTICATED),
            code = exception.code,
        )
        is InsufficientScopeException -> ProblemDescriptor(
            status = HttpStatus.FORBIDDEN.value(),
            title = "Insufficient Scope",
            detail = ErrorDetails.detailFor(TelemetryAttributes.INSUFFICIENT_SCOPE),
            code = exception.code,
        )
        is PermissionDeniedException -> ProblemDescriptor(
            status = HttpStatus.FORBIDDEN.value(),
            title = "Permission Denied",
            detail = ErrorDetails.detailFor(TelemetryAttributes.PERMISSION_DENIED),
            code = exception.code,
        )
        is ConflictException -> ProblemDescriptor(
            status = HttpStatus.CONFLICT.value(),
            title = "Conflict",
            detail = ErrorDetails.detailFor(TelemetryAttributes.CONFLICT),
            code = exception.code,
        )
        is UpstreamErrorException -> ProblemDescriptor(
            status = HttpStatus.BAD_GATEWAY.value(),
            title = "Upstream Error",
            detail = ErrorDetails.detailFor(TelemetryAttributes.UPSTREAM_ERROR),
            code = exception.code,
        )
        is UpstreamInvalidPayloadException -> ProblemDescriptor(
            status = HttpStatus.BAD_GATEWAY.value(),
            title = "Upstream Invalid Payload",
            detail = ErrorDetails.detailFor(TelemetryAttributes.UPSTREAM_INVALID_PAYLOAD),
            code = exception.code,
        )
        is PartialFailureException -> ProblemDescriptor(
            status = HttpStatus.BAD_GATEWAY.value(),
            title = "Partial Failure",
            detail = ErrorDetails.detailFor(TelemetryAttributes.PARTIAL_FAILURE),
            code = exception.code,
        )
        is SoundeoUnavailableException -> ProblemDescriptor(
            status = HttpStatus.BAD_GATEWAY.value(),
            title = "Soundeo Unavailable",
            detail = ErrorDetails.detailFor(TelemetryAttributes.SOUNDEO_UNAVAILABLE),
            code = exception.code,
        )
        is SoundeoNotConfiguredException -> ProblemDescriptor(
            status = HttpStatus.CONFLICT.value(),
            title = "Soundeo Not Configured",
            detail = ErrorDetails.detailFor(TelemetryAttributes.SOUNDEO_NOT_CONFIGURED),
            code = exception.code,
        )
    }

    fun forStatus(status: Int): ProblemDescriptor {
        val code = TelemetryAttributes.errorCodeFor(status)
        val title = HttpStatus.resolve(status)?.reasonPhrase ?: "Error"
        return ProblemDescriptor(
            status = status,
            title = title,
            detail = ErrorDetails.detailFor(code),
            code = code,
        )
    }

    fun unexpected(): ProblemDescriptor = ProblemDescriptor(
        status = HttpStatus.INTERNAL_SERVER_ERROR.value(),
        title = "Internal Server Error",
        detail = ErrorDetails.UNEXPECTED,
        code = TelemetryAttributes.DOMAIN_ERROR,
    )
}
