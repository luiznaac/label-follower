package com.rafaelfo.labelfollower.api

import com.rafaelfo.labelfollower.models.CandidateEvidence
import com.rafaelfo.labelfollower.models.CandidateStatus
import com.rafaelfo.labelfollower.models.CandidateTriggerSource
import com.rafaelfo.labelfollower.models.LabelCandidate
import com.rafaelfo.labelfollower.usecases.LabelCandidateReviewer
import com.rafaelfo.labelfollower.usecases.error.ConflictException
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter
import org.springframework.http.converter.json.ProblemDetailJacksonMixin
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule

class LabelCandidatesControllerTest : DescribeSpec({

    describe("the candidate endpoints") {

        val reviewer = mockk<LabelCandidateReviewer>()
        val harness = harness(reviewer)
        val candidate = candidate(id = 7, status = CandidateStatus.PENDING)

        beforeTest {
            every { reviewer.list(any()) } returns listOf(candidate)
            every { reviewer.confirm(any(), any(), any()) } returns candidate
            every { reviewer.reject(any()) } returns candidate
        }

        afterTest {
            clearMocks(reviewer)
        }

        it("lists pending candidates by default with the mirrored camelCase shape") {
            val response = harness.mockMvc.perform(get("/label/candidates"))
                .andReturn().response

            response.status shouldBe 200
            response.contentType shouldBe MediaType.APPLICATION_JSON_VALUE
            val body = harness.mapper.readTree(response.contentAsString)
            body.size() shouldBe 1
            val item = body[0]
            item["id"].asInt() shouldBe 7
            item["label"].asText() shouldBe "Monstercat"
            item["albumName"].asText() shouldBe "Uncaged Vol. 1"
            item["artists"].asText() shouldBe "Artist A, Artist B"
            item["releaseDate"].asText() shouldBe "2026-12-01"
            item["spotifyAlbumId"].asText() shouldBe "album-1"
            item["spotifyTrackId"].asText() shouldBe "track-1"
            item["trackName"].asText() shouldBe "Surface"
            item["reportedLabel"].asText() shouldBe "Different Label"
            item["ownerKeys"].values().map { it.asText() }.toSet() shouldBe setOf("monstercat")
            item["triggerSource"].asText() shouldBe "owner"
            item["status"].asText() shouldBe "pending"
            verify(exactly = 1) { reviewer.list(CandidateStatus.PENDING) }
        }

        it("forwards an explicit status filter") {
            harness.mockMvc.perform(get("/label/candidates").param("status", "accepted"))
                .andReturn().response.status shouldBe 200

            verify(exactly = 1) { reviewer.list(CandidateStatus.ACCEPTED) }
        }

        it("rejects an unknown status filter with 400 invalid_argument") {
            val response = harness.mockMvc.perform(get("/label/candidates").param("status", "maybe"))
                .andReturn().response

            response.status shouldBe 400
            harness.mapper.readTree(response.contentAsString)["code"].asText() shouldBe "invalid_argument"
            verify(exactly = 0) { reviewer.list(any()) }
        }

        it("confirms with both add flags defaulting to true when the body is omitted") {
            val response = harness.mockMvc.perform(post("/label/candidates/7/confirm"))
                .andReturn().response

            response.status shouldBe 204
            response.contentAsString shouldBe ""
            verify(exactly = 1) { reviewer.confirm(7, addAlias = true, addOwners = true) }
        }

        it("confirms with both add flags defaulting to true when the body is empty") {
            harness.mockMvc.perform(
                post("/label/candidates/7/confirm")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{}"),
            ).andReturn().response.status shouldBe 204

            verify(exactly = 1) { reviewer.confirm(7, addAlias = true, addOwners = true) }
        }

        it("defaults an omitted confirm flag to true while forwarding the provided one") {
            harness.mockMvc.perform(
                post("/label/candidates/7/confirm")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"addAlias":false}"""),
            ).andReturn().response.status shouldBe 204

            verify(exactly = 1) { reviewer.confirm(7, addAlias = false, addOwners = true) }
        }

        it("forwards explicit confirm flags") {
            harness.mockMvc.perform(
                post("/label/candidates/7/confirm")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"addAlias":false,"addOwners":true}"""),
            ).andReturn().response.status shouldBe 204

            verify(exactly = 1) { reviewer.confirm(7, addAlias = false, addOwners = true) }
        }

        it("rejects a candidate with 204 and no body") {
            val response = harness.mockMvc.perform(post("/label/candidates/7/reject"))
                .andReturn().response

            response.status shouldBe 204
            response.contentAsString shouldBe ""
            verify(exactly = 1) { reviewer.reject(7) }
        }

        it("maps an unknown candidate to 404 resource_not_found on confirm and reject") {
            every { reviewer.confirm(any(), any(), any()) } throws ResourceNotFoundException()
            every { reviewer.reject(any()) } throws ResourceNotFoundException()

            val calls = listOf(
                { harness.mockMvc.perform(post("/label/candidates/99/confirm")).andReturn().response },
                { harness.mockMvc.perform(post("/label/candidates/99/reject")).andReturn().response },
            )
            for (call in calls) {
                val response = call()

                response.status shouldBe 404
                response.contentType shouldBe MediaType.APPLICATION_PROBLEM_JSON_VALUE
                val body = harness.mapper.readTree(response.contentAsString)
                body["title"].asText() shouldBe "Resource Not Found"
                body["code"].asText() shouldBe "resource_not_found"
            }
        }

        it("maps a non-pending candidate to 409 conflict on confirm and reject") {
            every { reviewer.confirm(any(), any(), any()) } throws ConflictException()
            every { reviewer.reject(any()) } throws ConflictException()

            val calls = listOf(
                { harness.mockMvc.perform(post("/label/candidates/7/confirm")).andReturn().response },
                { harness.mockMvc.perform(post("/label/candidates/7/reject")).andReturn().response },
            )
            for (call in calls) {
                val response = call()

                response.status shouldBe 409
                response.contentType shouldBe MediaType.APPLICATION_PROBLEM_JSON_VALUE
                val body = harness.mapper.readTree(response.contentAsString)
                body["title"].asText() shouldBe "Conflict"
                body["code"].asText() shouldBe "conflict"
            }
        }
    }
})

private class CandidateHarness(val mockMvc: MockMvc, val mapper: JsonMapper)

private fun harness(reviewer: LabelCandidateReviewer): CandidateHarness {
    val mapper: JsonMapper = JsonMapper.builder()
        .addModule(KotlinModule.Builder().build())
        .addMixIn(ProblemDetail::class.java, ProblemDetailJacksonMixin::class.java)
        .build()
    val mockMvc = MockMvcBuilders.standaloneSetup(LabelCandidatesController(reviewer))
        .setControllerAdvice(ProblemDetailsAdvice())
        .setMessageConverters(JacksonJsonHttpMessageConverter(mapper))
        .build()
    return CandidateHarness(mockMvc, mapper)
}

private fun candidate(
    id: Int,
    status: CandidateStatus,
): LabelCandidate = LabelCandidate(
    id = id,
    labelCanonicalName = "monstercat",
    labelDisplayName = "Monstercat",
    evidence = CandidateEvidence(
        spotifyAlbumId = "album-1",
        spotifyTrackId = "track-1",
        albumName = "Uncaged Vol. 1",
        artists = "Artist A, Artist B",
        releaseDate = "2026-12-01",
        trackName = "Surface",
        reportedLabel = "Different Label",
        ownerKeys = setOf("monstercat"),
        triggerSource = CandidateTriggerSource.OWNER,
    ),
    status = status,
)
