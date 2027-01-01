package com.rafaelfo.labelfollower.api

import com.rafaelfo.labelfollower.usecases.ConsolidateOutcome
import com.rafaelfo.labelfollower.usecases.ConsolidateOutcomeError
import com.rafaelfo.labelfollower.usecases.ConsolidateStage
import com.rafaelfo.labelfollower.usecases.ConsolidateStatus
import com.rafaelfo.labelfollower.usecases.Consolidator
import com.rafaelfo.labelfollower.usecases.error.ConflictException
import com.rafaelfo.labelfollower.usecases.error.PartialFailureException
import com.rafaelfo.labelfollower.usecases.error.UnauthenticatedException
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter
import org.springframework.http.converter.json.ProblemDetailJacksonMixin
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule

class ConsolidatorControllerTest : DescribeSpec({

    val consolidator = mockk<Consolidator>()
    val harness = harness(consolidator)

    afterEach {
        clearMocks(consolidator)
    }

    describe("POST /consolidate") {

        it("returns 200 with one flat outcome per label") {
            every { consolidator.consolidate() } returns listOf(
                ConsolidateOutcome(
                    label = "Monstercat",
                    status = ConsolidateStatus.SUCCEEDED,
                    newTrackCount = 2,
                    playlistId = "playlist-1",
                    failedStage = null,
                    error = null,
                ),
                ConsolidateOutcome(
                    label = "NCS",
                    status = ConsolidateStatus.NO_NEW_TRACKS,
                    newTrackCount = 0,
                    playlistId = null,
                    failedStage = null,
                    error = null,
                ),
            )

            val response = harness.mockMvc.perform(post("/consolidate"))
                .andReturn().response

            response.status shouldBe 200
            response.contentType shouldBe MediaType.APPLICATION_JSON_VALUE
            val body = harness.mapper.readTree(response.contentAsString)
            val outcomes = body["outcomes"]
            outcomes.size() shouldBe 2

            val first = outcomes[0]
            first["label"].asString() shouldBe "Monstercat"
            first["status"].asString() shouldBe "succeeded"
            first["newTrackCount"].asInt() shouldBe 2
            first["playlistId"].asString() shouldBe "playlist-1"
            first.get("failedStage").isNull shouldBe true
            first.get("error").isNull shouldBe true

            val second = outcomes[1]
            second["label"].asString() shouldBe "NCS"
            second["status"].asString() shouldBe "no_new_tracks"
            second["newTrackCount"].asInt() shouldBe 0
            second.get("playlistId").isNull shouldBe true
            second.get("failedStage").isNull shouldBe true
            second.get("error").isNull shouldBe true
        }

        it("returns 200 with an empty outcomes array for zero followed labels") {
            every { consolidator.consolidate() } returns emptyList()

            val response = harness.mockMvc.perform(post("/consolidate"))
                .andReturn().response

            response.status shouldBe 200
            harness.mapper.readTree(response.contentAsString)["outcomes"].size() shouldBe 0
        }

        it("returns 502 partial_failure carrying the same outcomes array as an extension") {
            val outcomes = listOf(
                ConsolidateOutcome(
                    label = "Monstercat",
                    status = ConsolidateStatus.FAILED,
                    newTrackCount = 1,
                    playlistId = "playlist-1",
                    failedStage = ConsolidateStage.PLAYLIST_ADD,
                    error = ConsolidateOutcomeError(
                        code = "upstream_error",
                        detail = "The upstream service failed to respond.",
                    ),
                ),
                ConsolidateOutcome(
                    label = "NCS",
                    status = ConsolidateStatus.SUCCEEDED,
                    newTrackCount = 3,
                    playlistId = "playlist-2",
                    failedStage = null,
                    error = null,
                ),
            )
            every { consolidator.consolidate() } throws PartialFailureException(outcomes)

            val response = harness.mockMvc.perform(post("/consolidate"))
                .andReturn().response

            response.status shouldBe 502
            response.contentType shouldBe MediaType.APPLICATION_PROBLEM_JSON_VALUE
            val body = harness.mapper.readTree(response.contentAsString)
            body["type"].asString() shouldBe "about:blank"
            body["title"].asString() shouldBe "Partial Failure"
            body["status"].asInt() shouldBe 502
            body["detail"].asString() shouldBe "Some labels failed to consolidate."
            body["instance"].asString() shouldBe "/consolidate"
            body["code"].asString() shouldBe "partial_failure"

            val failure = body["outcomes"][0]
            failure["label"].asString() shouldBe "Monstercat"
            failure["status"].asString() shouldBe "failed"
            failure["newTrackCount"].asInt() shouldBe 1
            failure["playlistId"].asString() shouldBe "playlist-1"
            failure["failedStage"].asString() shouldBe "playlist_add"
            failure["error"]["code"].asString() shouldBe "upstream_error"
            failure["error"]["detail"].asString() shouldBe "The upstream service failed to respond."
            body["outcomes"][1]["label"].asString() shouldBe "NCS"
            body["outcomes"][1]["status"].asString() shouldBe "succeeded"
        }

        it("returns 401 unauthenticated with no outcomes extension") {
            every { consolidator.consolidate() } throws UnauthenticatedException()

            val response = harness.mockMvc.perform(post("/consolidate"))
                .andReturn().response

            response.status shouldBe 401
            response.contentType shouldBe MediaType.APPLICATION_PROBLEM_JSON_VALUE
            val body = harness.mapper.readTree(response.contentAsString)
            body["title"].asString() shouldBe "Unauthenticated"
            body["instance"].asString() shouldBe "/consolidate"
            body["code"].asString() shouldBe "unauthenticated"
            body.get("outcomes") shouldBe null
        }

        it("returns 409 conflict with no outcomes extension") {
            every { consolidator.consolidate() } throws ConflictException()

            val response = harness.mockMvc.perform(post("/consolidate"))
                .andReturn().response

            response.status shouldBe 409
            response.contentType shouldBe MediaType.APPLICATION_PROBLEM_JSON_VALUE
            val body = harness.mapper.readTree(response.contentAsString)
            body["title"].asString() shouldBe "Conflict"
            body["instance"].asString() shouldBe "/consolidate"
            body["code"].asString() shouldBe "conflict"
            body.get("outcomes") shouldBe null
        }
    }
})

private class ConsolidateHarness(val mockMvc: MockMvc, val mapper: JsonMapper)

private fun harness(consolidator: Consolidator): ConsolidateHarness {
    val mapper: JsonMapper = JsonMapper.builder()
        .addModule(KotlinModule.Builder().build())
        .addMixIn(ProblemDetail::class.java, ProblemDetailJacksonMixin::class.java)
        .build()
    val mockMvc = MockMvcBuilders.standaloneSetup(ConsolidatorController(consolidator))
        .setControllerAdvice(ProblemDetailsAdvice())
        .setMessageConverters(JacksonJsonHttpMessageConverter(mapper))
        .build()
    return ConsolidateHarness(mockMvc, mapper)
}
