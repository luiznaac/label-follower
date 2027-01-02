package com.rafaelfo.labelfollower.usecases.error

import com.rafaelfo.labelfollower.usecases.ConsolidateOutcome
import com.rafaelfo.labelfollower.usecases.telemetry.TelemetryAttributes

/**
 * The bounded failure classes. Each carries its stable error code; the transport maps the class
 * to its HTTP status and ProblemDetail body (`api/ErrorTaxonomy.kt`). `docs/observability.md` §3.
 */
sealed class DomainException(
    val code: String,
    cause: Throwable? = null,
) : RuntimeException(code, cause)

class ResourceNotFoundException(cause: Throwable? = null) :
    DomainException(TelemetryAttributes.RESOURCE_NOT_FOUND, cause)

class InvalidArgumentException(
    val field: String? = null,
    cause: Throwable? = null,
) : DomainException(TelemetryAttributes.INVALID_ARGUMENT, cause)

open class UnauthenticatedException(cause: Throwable? = null) :
    DomainException(TelemetryAttributes.UNAUTHENTICATED, cause)

class InsufficientScopeException(cause: Throwable? = null) :
    DomainException(TelemetryAttributes.INSUFFICIENT_SCOPE, cause)

class PermissionDeniedException(cause: Throwable? = null) :
    DomainException(TelemetryAttributes.PERMISSION_DENIED, cause)

class ConflictException(cause: Throwable? = null) :
    DomainException(TelemetryAttributes.CONFLICT, cause)

class UpstreamErrorException(cause: Throwable? = null) :
    DomainException(TelemetryAttributes.UPSTREAM_ERROR, cause)

class UpstreamInvalidPayloadException(cause: Throwable? = null) :
    DomainException(TelemetryAttributes.UPSTREAM_INVALID_PAYLOAD, cause)

class PartialFailureException(
    val outcomes: List<ConsolidateOutcome>,
    cause: Throwable? = null,
) : DomainException(TelemetryAttributes.PARTIAL_FAILURE, cause)

class SoundeoUnavailableException(cause: Throwable? = null) :
    DomainException(TelemetryAttributes.SOUNDEO_UNAVAILABLE, cause)

class SoundeoNotConfiguredException(cause: Throwable? = null) :
    DomainException(TelemetryAttributes.SOUNDEO_NOT_CONFIGURED, cause)
