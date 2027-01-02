package com.rafaelfo.labelfollower.api

import com.rafaelfo.labelfollower.config.telemetry.BoundaryTelemetry
import com.rafaelfo.labelfollower.usecases.error.DomainException
import com.rafaelfo.labelfollower.usecases.error.InvalidArgumentException
import com.rafaelfo.labelfollower.usecases.error.PartialFailureException
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.ServletWebRequest
import org.springframework.web.context.request.WebRequest
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler
import java.net.URI

private const val TYPE_ABOUT_BLANK = "about:blank"
private const val CODE_EXTENSION = "code"
private const val FIELD_EXTENSION = "field"
private const val OUTCOMES_EXTENSION = "outcomes"

/**
 * The one exception boundary: every API failure is rendered as an RFC 9457 ProblemDetail with the
 * stable `code` extension. Domain exceptions own their code and hand it to boundary telemetry;
 * framework rejections keep their framework status and the status-driven code map; unexpected
 * exceptions keep 500 so the boundary record carries the exception class name.
 */
@RestControllerAdvice
class ProblemDetailsAdvice : ResponseEntityExceptionHandler() {

    @ExceptionHandler(DomainException::class)
    fun handleDomainException(
        exception: DomainException,
        request: HttpServletRequest,
    ): ResponseEntity<Any> {
        request.setAttribute(BoundaryTelemetry.DOMAIN_ERROR_CODE_ATTRIBUTE, exception.code)
        val outcomes = (exception as? PartialFailureException)?.outcomes?.map { it.toResponse() }
        val field = (exception as? InvalidArgumentException)?.field
        return problemResponse(
            descriptor = ErrorTaxonomy.describe(exception),
            path = request.requestURI,
            outcomes = outcomes,
            field = field,
        )
    }

    @ExceptionHandler(Exception::class)
    fun handleUnexpectedException(request: HttpServletRequest): ResponseEntity<Any> =
        problemResponse(ErrorTaxonomy.unexpected(), request.requestURI)

    @Suppress("UNUSED_PARAMETER")
    override fun handleExceptionInternal(
        ex: Exception,
        body: Any?,
        headers: HttpHeaders,
        statusCode: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any> = problemResponse(
        ErrorTaxonomy.forStatus(statusCode.value()),
        pathOf(request),
        headers,
    )

    private fun problemResponse(
        descriptor: ProblemDescriptor,
        path: String,
        headers: HttpHeaders = HttpHeaders(),
        outcomes: List<ConsolidateOutcomeResponse>? = null,
        field: String? = null,
    ): ResponseEntity<Any> {
        val problem = ProblemDetail.forStatus(descriptor.status).apply {
            type = URI.create(TYPE_ABOUT_BLANK)
            title = descriptor.title
            detail = descriptor.detail
            instance = URI.create(path.ifBlank { "/" })
            setProperty(CODE_EXTENSION, descriptor.code)
            outcomes?.let { setProperty(OUTCOMES_EXTENSION, it) }
            field?.let { setProperty(FIELD_EXTENSION, it) }
        }
        val responseHeaders = HttpHeaders().apply { putAll(headers) }
        responseHeaders.contentType = MediaType.APPLICATION_PROBLEM_JSON
        return ResponseEntity(problem, responseHeaders, HttpStatusCode.valueOf(descriptor.status))
    }

    private fun pathOf(request: WebRequest): String =
        (request as? ServletWebRequest)?.request?.requestURI
            ?: request.getDescription(false).removePrefix("uri=")
}
