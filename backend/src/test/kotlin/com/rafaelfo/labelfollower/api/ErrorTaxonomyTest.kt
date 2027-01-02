package com.rafaelfo.labelfollower.api

import com.rafaelfo.labelfollower.usecases.error.ConflictException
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
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class ErrorTaxonomyTest : DescribeSpec({

    describe("domain failure descriptors") {

        it("maps every bounded failure class to its status, title, detail and code") {
            val descriptors = listOf(
                ResourceNotFoundException(),
                InvalidArgumentException(),
                UnauthenticatedException(),
                InsufficientScopeException(),
                PermissionDeniedException(),
                ConflictException(),
                UpstreamErrorException(),
                UpstreamInvalidPayloadException(),
                PartialFailureException(emptyList()),
                SoundeoUnavailableException(),
                SoundeoNotConfiguredException(),
            ).associate { ErrorTaxonomy.describe(it) to it.code }

            descriptors shouldBe mapOf(
                ProblemDescriptor(
                    status = 404,
                    title = "Resource Not Found",
                    detail = "The requested resource was not found.",
                    code = "resource_not_found",
                ) to "resource_not_found",
                ProblemDescriptor(
                    status = 400,
                    title = "Invalid Argument",
                    detail = "The request contains an invalid argument.",
                    code = "invalid_argument",
                ) to "invalid_argument",
                ProblemDescriptor(
                    status = 401,
                    title = "Unauthenticated",
                    detail = "Authentication is required.",
                    code = "unauthenticated",
                ) to "unauthenticated",
                ProblemDescriptor(
                    status = 403,
                    title = "Insufficient Scope",
                    detail = "The Spotify connection is missing required scopes.",
                    code = "insufficient_scope",
                ) to "insufficient_scope",
                ProblemDescriptor(
                    status = 403,
                    title = "Permission Denied",
                    detail = "Permission to perform this action was denied.",
                    code = "permission_denied",
                ) to "permission_denied",
                ProblemDescriptor(
                    status = 409,
                    title = "Conflict",
                    detail = "The request conflicts with the current state of the resource.",
                    code = "conflict",
                ) to "conflict",
                ProblemDescriptor(
                    status = 502,
                    title = "Upstream Error",
                    detail = "The upstream service failed to respond.",
                    code = "upstream_error",
                ) to "upstream_error",
                ProblemDescriptor(
                    status = 502,
                    title = "Upstream Invalid Payload",
                    detail = "The upstream service returned an invalid payload.",
                    code = "upstream_invalid_payload",
                ) to "upstream_invalid_payload",
                ProblemDescriptor(
                    status = 502,
                    title = "Partial Failure",
                    detail = "Some labels failed to consolidate.",
                    code = "partial_failure",
                ) to "partial_failure",
                ProblemDescriptor(
                    status = 502,
                    title = "Soundeo Unavailable",
                    detail = "The Soundeo service is unavailable or its credentials were rejected.",
                    code = "soundeo_unavailable",
                ) to "soundeo_unavailable",
                ProblemDescriptor(
                    status = 409,
                    title = "Soundeo Not Configured",
                    detail = "Configure the Soundeo playlists before running a check.",
                    code = "soundeo_not_configured",
                ) to "soundeo_not_configured",
            )
        }
    }

    describe("framework status-driven descriptors") {

        it("maps each documented status to its bounded code while keeping the status") {
            val expected = mapOf(
                400 to "invalid_argument",
                401 to "unauthenticated",
                403 to "permission_denied",
                404 to "resource_not_found",
                409 to "conflict",
                422 to "invalid_argument",
                405 to "domain_error",
            )

            val actual = expected.keys.associateWith { status ->
                ErrorTaxonomy.forStatus(status).let { it.status to it.code }
            }

            actual shouldBe expected.mapValues { (status, code) -> status to code }
        }

        it("uses a stable English detail and the HTTP reason phrase as title") {
            val descriptor = ErrorTaxonomy.forStatus(404)

            descriptor.title shouldBe "Not Found"
            descriptor.detail shouldBe "The requested resource was not found."
        }
    }

    describe("unexpected failure descriptor") {

        it("maps to a 500 with the domain_error fallback code") {
            ErrorTaxonomy.unexpected() shouldBe ProblemDescriptor(
                status = 500,
                title = "Internal Server Error",
                detail = "An unexpected error occurred.",
                code = "domain_error",
            )
        }
    }
})
