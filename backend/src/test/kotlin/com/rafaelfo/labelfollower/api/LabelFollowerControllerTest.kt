package com.rafaelfo.labelfollower.api

import com.rafaelfo.labelfollower.models.Isrc
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.TrackInput
import com.rafaelfo.labelfollower.usecases.FollowedLabel
import com.rafaelfo.labelfollower.usecases.LabelFollower
import com.rafaelfo.labelfollower.usecases.LabelResolution
import com.rafaelfo.labelfollower.usecases.ResolvedTrack
import com.rafaelfo.labelfollower.usecases.error.PermissionDeniedException
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import com.rafaelfo.labelfollower.usecases.error.UnauthenticatedException
import com.rafaelfo.labelfollower.usecases.error.UpstreamErrorException
import com.rafaelfo.labelfollower.usecases.error.UpstreamInvalidPayloadException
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

private const val TRACK_ID = "4uLU6hMCjMI75M1A2tKUQC"
private const val CANONICAL_ISRC = "USRC11700001"

class LabelFollowerControllerTest : DescribeSpec({

    val labelFollower = mockk<LabelFollower>()
    val harness = harness(labelFollower)
    val label = Label(
        canonicalName = "monstercat",
        displayName = "Monstercat",
        aliases = setOf("Monstercat Records", "Monstercat"),
        ownerKeys = setOf("monstercat", "another owner"),
        artistIds = setOf("artist-2", "artist-1"),
        copyrights = setOf("℗ 2026 Monstercat"),
    )
    val resolution = LabelResolution(
        track = ResolvedTrack(
            isrc = CANONICAL_ISRC,
            name = "Track 1",
            spotifyId = "track-1",
            artists = listOf("Artist A", "Artist B"),
        ),
        label = label,
        followed = false,
    )
    val followedLabel = FollowedLabel(label = label, recordedTrackCount = 2)

    afterEach {
        clearMocks(labelFollower)
    }

    describe("GET /label/resolve") {

        it("returns the resolved track, label signature and followed flag") {
            every { labelFollower.resolve(TrackInput.ByIsrc(Isrc.parse(CANONICAL_ISRC))) } returns resolution

            val response = harness.mockMvc.perform(get("/label/resolve").param("input", "us-rc1-17-00001"))
                .andReturn().response

            response.status shouldBe 200
            response.contentType shouldBe MediaType.APPLICATION_JSON_VALUE
            val body = harness.mapper.readTree(response.contentAsString)
            body["followed"].asBoolean() shouldBe false
            val track = body["track"]
            track["isrc"].asString() shouldBe CANONICAL_ISRC
            track["name"].asString() shouldBe "Track 1"
            track["spotifyId"].asString() shouldBe "track-1"
            track["artists"].values().map { it.asString() } shouldBe listOf("Artist A", "Artist B")
            val labelJson = body["label"]
            labelJson["displayName"].asString() shouldBe "Monstercat"
            labelJson["aliases"].values().map { it.asString() } shouldBe listOf("Monstercat", "Monstercat Records")
            labelJson["ownerKeys"].values().map { it.asString() } shouldBe listOf("another owner", "monstercat")
            labelJson["artists"].values().map { it.asString() } shouldBe listOf("artist-1", "artist-2")
            verify(exactly = 1) { labelFollower.resolve(TrackInput.ByIsrc(Isrc.parse(CANONICAL_ISRC))) }
        }

        it("parses a Spotify track link with a locale prefix and query parameters") {
            every { labelFollower.resolve(TrackInput.BySpotifyId(TRACK_ID)) } returns
                resolution.copy(followed = true)

            val response = harness.mockMvc.perform(
                get("/label/resolve")
                    .param("input", "https://open.spotify.com/intl-pt/track/$TRACK_ID?si=abc"),
            ).andReturn().response

            response.status shouldBe 200
            harness.mapper.readTree(response.contentAsString)["followed"].asBoolean() shouldBe true
            verify(exactly = 1) { labelFollower.resolve(TrackInput.BySpotifyId(TRACK_ID)) }
        }

        it("rejects malformed input with 400 invalid_argument without calling the usecase") {
            val response = harness.mockMvc.perform(get("/label/resolve").param("input", "not-a-track"))
                .andReturn().response

            response.status shouldBe 400
            response.contentType shouldBe MediaType.APPLICATION_PROBLEM_JSON_VALUE
            val body = harness.mapper.readTree(response.contentAsString)
            body["type"].asString() shouldBe "about:blank"
            body["title"].asString() shouldBe "Invalid Argument"
            body["status"].asInt() shouldBe 400
            body["detail"].asString() shouldBe "The request contains an invalid argument."
            body["instance"].asString() shouldBe "/label/resolve"
            body["code"].asString() shouldBe "invalid_argument"
            verify(exactly = 0) { labelFollower.resolve(any()) }
        }

        it("rejects a request without the input parameter as 400 invalid_argument") {
            val response = harness.mockMvc.perform(get("/label/resolve")).andReturn().response

            response.status shouldBe 400
            harness.mapper.readTree(response.contentAsString)["code"].asString() shouldBe "invalid_argument"
            verify(exactly = 0) { labelFollower.resolve(any()) }
        }

        it("maps unknown and upstream failures to their bounded codes") {
            val cases = listOf(
                Triple(ResourceNotFoundException(), 404, "resource_not_found"),
                Triple(UnauthenticatedException(), 401, "unauthenticated"),
                Triple(PermissionDeniedException(), 403, "permission_denied"),
                Triple(UpstreamErrorException(), 502, "upstream_error"),
                Triple(UpstreamInvalidPayloadException(), 502, "upstream_invalid_payload"),
            )

            for ((failure, status, code) in cases) {
                every { labelFollower.resolve(any()) } throws failure

                val response = harness.mockMvc.perform(
                    get("/label/resolve").param("input", CANONICAL_ISRC),
                ).andReturn().response

                response.status shouldBe status
                response.contentType shouldBe MediaType.APPLICATION_PROBLEM_JSON_VALUE
                val body = harness.mapper.readTree(response.contentAsString)
                body["status"].asInt() shouldBe status
                body["code"].asString() shouldBe code
                body["instance"].asString() shouldBe "/label/resolve"
            }
        }
    }

    describe("POST /label/follow") {

        it("re-resolves the input and returns the followed label with its recorded track count") {
            every { labelFollower.follow(TrackInput.BySpotifyId(TRACK_ID)) } returns followedLabel

            val response = harness.mockMvc.perform(
                post("/label/follow")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"input":"spotify:track:$TRACK_ID"}"""),
            ).andReturn().response

            response.status shouldBe 200
            response.contentType shouldBe MediaType.APPLICATION_JSON_VALUE
            val body = harness.mapper.readTree(response.contentAsString)
            body["displayName"].asString() shouldBe "Monstercat"
            body["aliases"].values().map { it.asString() } shouldBe listOf("Monstercat", "Monstercat Records")
            body["ownerKeys"].values().map { it.asString() } shouldBe listOf("another owner", "monstercat")
            body["artists"].values().map { it.asString() } shouldBe listOf("artist-1", "artist-2")
            body["recordedTrackCount"].asInt() shouldBe 2
            verify(exactly = 1) { labelFollower.follow(TrackInput.BySpotifyId(TRACK_ID)) }
        }

        it("rejects malformed input with 400 invalid_argument without calling the usecase") {
            val response = harness.mockMvc.perform(
                post("/label/follow")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"input":"https://open.spotify.com/album/$TRACK_ID"}"""),
            ).andReturn().response

            response.status shouldBe 400
            response.contentType shouldBe MediaType.APPLICATION_PROBLEM_JSON_VALUE
            val body = harness.mapper.readTree(response.contentAsString)
            body["title"].asString() shouldBe "Invalid Argument"
            body["instance"].asString() shouldBe "/label/follow"
            body["code"].asString() shouldBe "invalid_argument"
            verify(exactly = 0) { labelFollower.follow(any()) }
        }

        it("rejects a body without the input field as 400 invalid_argument") {
            val response = harness.mockMvc.perform(
                post("/label/follow")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{}"),
            ).andReturn().response

            response.status shouldBe 400
            harness.mapper.readTree(response.contentAsString)["code"].asString() shouldBe "invalid_argument"
            verify(exactly = 0) { labelFollower.follow(any()) }
        }

        it("maps an unknown track to 404 resource_not_found") {
            every { labelFollower.follow(any()) } throws ResourceNotFoundException()

            val response = harness.mockMvc.perform(
                post("/label/follow")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"input":"$CANONICAL_ISRC"}"""),
            ).andReturn().response

            response.status shouldBe 404
            val body = harness.mapper.readTree(response.contentAsString)
            body["title"].asString() shouldBe "Resource Not Found"
            body["code"].asString() shouldBe "resource_not_found"
            body["instance"].asString() shouldBe "/label/follow"
        }
    }

    describe("GET /label/followed") {

        it("returns the followed labels with their recorded track counts") {
            every { labelFollower.followedLabels() } returns listOf(
                followedLabel,
                FollowedLabel(label = Label.seed("NCS"), recordedTrackCount = 0),
            )

            val response = harness.mockMvc.perform(get("/label/followed")).andReturn().response

            response.status shouldBe 200
            response.contentType shouldBe MediaType.APPLICATION_JSON_VALUE
            val body = harness.mapper.readTree(response.contentAsString)
            body.size() shouldBe 2
            val first = body[0]
            first["displayName"].asString() shouldBe "Monstercat"
            first["aliases"].values().map { it.asString() } shouldBe listOf("Monstercat", "Monstercat Records")
            first["ownerKeys"].values().map { it.asString() } shouldBe listOf("another owner", "monstercat")
            first["artists"].values().map { it.asString() } shouldBe listOf("artist-1", "artist-2")
            first["recordedTrackCount"].asInt() shouldBe 2
            body[1]["displayName"].asString() shouldBe "NCS"
            body[1]["recordedTrackCount"].asInt() shouldBe 0
        }

        it("returns an empty array when no label is followed") {
            every { labelFollower.followedLabels() } returns emptyList()

            val response = harness.mockMvc.perform(get("/label/followed")).andReturn().response

            response.status shouldBe 200
            harness.mapper.readTree(response.contentAsString).size() shouldBe 0
        }
    }
})

private class LabelFollowerHarness(val mockMvc: MockMvc, val mapper: JsonMapper)

private fun harness(labelFollower: LabelFollower): LabelFollowerHarness {
    val mapper: JsonMapper = JsonMapper.builder()
        .addModule(KotlinModule.Builder().build())
        .addMixIn(ProblemDetail::class.java, ProblemDetailJacksonMixin::class.java)
        .build()
    val mockMvc = MockMvcBuilders.standaloneSetup(LabelFollowerController(labelFollower))
        .setControllerAdvice(ProblemDetailsAdvice())
        .setMessageConverters(JacksonJsonHttpMessageConverter(mapper))
        .build()
    return LabelFollowerHarness(mockMvc, mapper)
}
