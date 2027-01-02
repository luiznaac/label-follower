package com.rafaelfo.labelfollower.api

import com.rafaelfo.labelfollower.usecases.ConsolidateOutcome
import com.rafaelfo.labelfollower.usecases.ConsolidateOutcomeError
import com.rafaelfo.labelfollower.usecases.ConsolidateStage
import com.rafaelfo.labelfollower.usecases.ConsolidateStatus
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
import io.kotest.matchers.string.shouldNotContain
import org.springframework.context.annotation.Profile
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter
import org.springframework.http.converter.json.ProblemDetailJacksonMixin
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule

class ProblemDetailsAdviceTest : DescribeSpec({

    describe("the ProblemDetails advice") {

        it("renders every bounded failure class with its status, title, detail, instance and code") {
            val harness = harness()
            val expected = listOf(
                Triple("resource_not_found", 404, "Resource Not Found"),
                Triple("invalid_argument", 400, "Invalid Argument"),
                Triple("unauthenticated", 401, "Unauthenticated"),
                Triple("insufficient_scope", 403, "Insufficient Scope"),
                Triple("permission_denied", 403, "Permission Denied"),
                Triple("conflict", 409, "Conflict"),
                Triple("upstream_error", 502, "Upstream Error"),
                Triple("upstream_invalid_payload", 502, "Upstream Invalid Payload"),
                Triple("partial_failure", 502, "Partial Failure"),
                Triple("soundeo_unavailable", 502, "Soundeo Unavailable"),
                Triple("soundeo_not_configured", 409, "Soundeo Not Configured"),
            )

            for ((code, status, title) in expected) {
                val response = harness.mockMvc.perform(get("/domain/$code"))
                    .andReturn().response

                response.status shouldBe status
                response.contentType shouldBe MediaType.APPLICATION_PROBLEM_JSON_VALUE
                val body = harness.mapper.readTree(response.contentAsString)
                body["type"].asString() shouldBe "about:blank"
                body["title"].asString() shouldBe title
                body["status"].asInt() shouldBe status
                body["detail"].asString() shouldNotContain "secret"
                body["detail"].asString().isNotBlank() shouldBe true
                body["instance"].asString() shouldBe "/domain/$code"
                body["code"].asString() shouldBe code
            }
        }

        it("carries the offending field extension on a field-targeted invalid argument") {
            val harness = harness()

            val response = harness.mockMvc.perform(get("/domain/invalid_argument_field"))
                .andReturn().response

            response.status shouldBe 400
            val body = harness.mapper.readTree(response.contentAsString)
            body["code"].asString() shouldBe "invalid_argument"
            body["field"].asString() shouldBe "sourcePlaylistId"
        }

        it("carries the consolidation outcomes extension on a partial failure") {
            val harness = harness()

            val response = harness.mockMvc.perform(get("/partial-failure-outcomes"))
                .andReturn().response

            response.status shouldBe 502
            response.contentType shouldBe MediaType.APPLICATION_PROBLEM_JSON_VALUE
            val body = harness.mapper.readTree(response.contentAsString)
            body["type"].asString() shouldBe "about:blank"
            body["title"].asString() shouldBe "Partial Failure"
            body["status"].asInt() shouldBe 502
            body["detail"].asString() shouldBe "Some labels failed to consolidate."
            body["instance"].asString() shouldBe "/partial-failure-outcomes"
            body["code"].asString() shouldBe "partial_failure"

            val outcomes = body["outcomes"]
            outcomes.size() shouldBe 2
            outcomes[0]["label"].asString() shouldBe "Label A"
            outcomes[0]["status"].asString() shouldBe "failed"
            outcomes[0]["newTrackCount"].asInt() shouldBe 2
            outcomes[0]["playlistId"].asString() shouldBe "playlist-1"
            outcomes[0]["failedStage"].asString() shouldBe "playlist_add"
            outcomes[0]["error"]["code"].asString() shouldBe "upstream_error"
            outcomes[0]["error"]["detail"].asString() shouldBe "The upstream service failed to respond."
            outcomes[1]["label"].asString() shouldBe "Label B"
            outcomes[1]["status"].asString() shouldBe "no_new_tracks"
            outcomes[1]["newTrackCount"].asInt() shouldBe 0
            outcomes[1].get("playlistId").isNull shouldBe true
            outcomes[1].get("failedStage").isNull shouldBe true
            outcomes[1].get("error").isNull shouldBe true
        }

        it("keeps framework rejection statuses and maps them through the status-driven code map") {
            val harness = harness()
            val expected = mapOf(
                400 to "invalid_argument",
                401 to "unauthenticated",
                403 to "permission_denied",
                404 to "resource_not_found",
                409 to "conflict",
                422 to "invalid_argument",
                405 to "domain_error",
            )

            for ((status, code) in expected) {
                val response = harness.mockMvc.perform(get("/framework/$status"))
                    .andReturn().response

                response.status shouldBe status
                response.contentType shouldBe MediaType.APPLICATION_PROBLEM_JSON_VALUE
                val body = harness.mapper.readTree(response.contentAsString)
                body["type"].asString() shouldBe "about:blank"
                body["status"].asInt() shouldBe status
                body["title"].asString() shouldBe HttpStatus.valueOf(status).reasonPhrase
                body["instance"].asString() shouldBe "/framework/$status"
                body["code"].asString() shouldBe code
            }
        }

        it("maps a malformed request body to 400 invalid_argument without leaking the parser text") {
            val harness = harness()

            val response = harness.mockMvc.perform(
                post("/echo")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"value\": secret"),
            ).andReturn().response

            response.status shouldBe 400
            val body = harness.mapper.readTree(response.contentAsString)
            body["code"].asString() shouldBe "invalid_argument"
            body["title"].asString() shouldBe "Bad Request"
            body["instance"].asString() shouldBe "/echo"
            body["detail"].asString() shouldBe "The request contains an invalid argument."
        }

        it("maps an unsupported media type to its framework status with the domain_error fallback") {
            val harness = harness()

            val response = harness.mockMvc.perform(
                post("/echo")
                    .contentType(MediaType.TEXT_PLAIN)
                    .content("plain"),
            ).andReturn().response

            response.status shouldBe 415
            val body = harness.mapper.readTree(response.contentAsString)
            body["code"].asString() shouldBe "domain_error"
            body["title"].asString() shouldBe "Unsupported Media Type"
            body["instance"].asString() shouldBe "/echo"
        }

        it("renders an unexpected exception as a stable 500 ProblemDetail without the exception text") {
            val harness = harness()

            val response = harness.mockMvc.perform(get("/unexpected"))
                .andReturn().response

            response.status shouldBe 500
            response.contentType shouldBe MediaType.APPLICATION_PROBLEM_JSON_VALUE
            val raw = response.contentAsString
            raw shouldNotContain "secret-internal-message"
            val body = harness.mapper.readTree(raw)
            body["type"].asString() shouldBe "about:blank"
            body["title"].asString() shouldBe "Internal Server Error"
            body["status"].asInt() shouldBe 500
            body["detail"].asString() shouldBe "An unexpected error occurred."
            body["instance"].asString() shouldBe "/unexpected"
            body["code"].asString() shouldBe "domain_error"
        }
    }
})

private class AdviceHarness(val mockMvc: MockMvc, val mapper: JsonMapper)

private fun harness(): AdviceHarness {
    val mapper: JsonMapper = JsonMapper.builder()
        .addModule(KotlinModule.Builder().build())
        .addMixIn(ProblemDetail::class.java, ProblemDetailJacksonMixin::class.java)
        .build()
    val mockMvc = MockMvcBuilders.standaloneSetup(AdviceTestController())
        .setControllerAdvice(ProblemDetailsAdvice())
        .setMessageConverters(JacksonJsonHttpMessageConverter(mapper))
        .build()
    return AdviceHarness(mockMvc, mapper)
}

@Profile("standalone-mockmvc")
@RestController
private class AdviceTestController {

    @GetMapping("/domain/{code}")
    fun domain(@PathVariable code: String): Nothing = throw when (code) {
        "resource_not_found" -> ResourceNotFoundException()
        "invalid_argument" -> InvalidArgumentException()
        "invalid_argument_field" -> InvalidArgumentException(field = "sourcePlaylistId")
        "unauthenticated" -> UnauthenticatedException()
        "insufficient_scope" -> InsufficientScopeException()
        "permission_denied" -> PermissionDeniedException()
        "conflict" -> ConflictException()
        "upstream_error" -> UpstreamErrorException()
        "upstream_invalid_payload" -> UpstreamInvalidPayloadException()
        "partial_failure" -> PartialFailureException(emptyList())
        "soundeo_unavailable" -> SoundeoUnavailableException()
        "soundeo_not_configured" -> SoundeoNotConfiguredException()
        else -> IllegalStateException("secret-internal-message")
    }

    @GetMapping("/framework/{status}")
    fun framework(@PathVariable status: Int): Nothing =
        throw ResponseStatusException(HttpStatus.valueOf(status))

    @GetMapping("/unexpected")
    fun unexpected(): Nothing = throw IllegalStateException("secret-internal-message")

    @GetMapping("/partial-failure-outcomes")
    fun partialFailureOutcomes(): Nothing = throw PartialFailureException(
        outcomes = listOf(
            ConsolidateOutcome(
                label = "Label A",
                status = ConsolidateStatus.FAILED,
                newTrackCount = 2,
                playlistId = "playlist-1",
                failedStage = ConsolidateStage.PLAYLIST_ADD,
                error = ConsolidateOutcomeError(
                    code = "upstream_error",
                    detail = "The upstream service failed to respond.",
                ),
            ),
            ConsolidateOutcome(
                label = "Label B",
                status = ConsolidateStatus.NO_NEW_TRACKS,
                newTrackCount = 0,
                playlistId = null,
                failedStage = null,
                error = null,
            ),
        ),
    )

    @PostMapping("/echo")
    fun echo(@RequestBody body: Map<String, String>) = body
}
