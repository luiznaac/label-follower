package com.rafaelfo.labelfollower.api

import com.rafaelfo.labelfollower.models.PlaylistSummary
import com.rafaelfo.labelfollower.models.SoundeoConfigView
import com.rafaelfo.labelfollower.models.SoundeoOutcome
import com.rafaelfo.labelfollower.models.SoundeoPlaylistRef
import com.rafaelfo.labelfollower.models.SoundeoRunCounts
import com.rafaelfo.labelfollower.models.SoundeoRunResult
import com.rafaelfo.labelfollower.models.SoundeoRunStatus
import com.rafaelfo.labelfollower.models.SoundeoTrackOutcome
import com.rafaelfo.labelfollower.usecases.SoundeoChecker
import com.rafaelfo.labelfollower.usecases.error.ConflictException
import com.rafaelfo.labelfollower.usecases.error.InsufficientScopeException
import com.rafaelfo.labelfollower.usecases.error.InvalidArgumentException
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import com.rafaelfo.labelfollower.usecases.error.SoundeoNotConfiguredException
import com.rafaelfo.labelfollower.usecases.error.SoundeoUnavailableException
import com.rafaelfo.labelfollower.usecases.error.UnauthenticatedException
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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule

class SoundeoControllerTest : DescribeSpec({

    val checker = mockk<SoundeoChecker>()
    val harness = harness(checker)

    val sourceId = "4pX2kL9sQe7mN1vT8wYb3C"
    val inSoundeoId = "7rB5nM3dF6hJ2kP9xQwZ4e"
    val notInSoundeoId = "2sW8cV4gT1yH6uJ3zXaN7m"
    val configured = SoundeoConfigView.configured(
        source = SoundeoPlaylistRef(sourceId, "pick", 132),
        inSoundeo = SoundeoPlaylistRef(inSoundeoId, "in soundeo", 57),
        notInSoundeo = SoundeoPlaylistRef(notInSoundeoId, "not in soundeo", 75),
    )

    afterTest {
        clearMocks(checker)
    }

    describe("GET /soundeo/config") {

        it("returns the unconfigured shape with null refs and no defaults") {
            every { checker.config() } returns SoundeoConfigView.unconfigured()

            val response = harness.mockMvc.perform(get("/soundeo/config"))
                .andReturn().response

            response.status shouldBe 200
            response.contentType shouldBe MediaType.APPLICATION_JSON_VALUE
            val body = harness.mapper.readTree(response.contentAsString)
            body["configured"].asBoolean() shouldBe false
            body.get("source").isNull shouldBe true
            body.get("inSoundeo").isNull shouldBe true
            body.get("notInSoundeo").isNull shouldBe true
        }

        it("returns the live-resolved refs with name and track count") {
            every { checker.config() } returns configured

            val response = harness.mockMvc.perform(get("/soundeo/config"))
                .andReturn().response

            response.status shouldBe 200
            val body = harness.mapper.readTree(response.contentAsString)
            body["configured"].asBoolean() shouldBe true
            body["source"]["id"].asString() shouldBe sourceId
            body["source"]["name"].asString() shouldBe "pick"
            body["source"]["trackCount"].asInt() shouldBe 132
            body["inSoundeo"]["name"].asString() shouldBe "in soundeo"
            body["notInSoundeo"]["trackCount"].asInt() shouldBe 75
        }

        it("returns a ref with null name and count when a stored playlist fails to resolve") {
            every { checker.config() } returns SoundeoConfigView.configured(
                source = SoundeoPlaylistRef(sourceId, "pick", 132),
                inSoundeo = SoundeoPlaylistRef(inSoundeoId, null, null),
                notInSoundeo = SoundeoPlaylistRef(notInSoundeoId, "not in soundeo", 75),
            )

            val response = harness.mockMvc.perform(get("/soundeo/config"))
                .andReturn().response

            val body = harness.mapper.readTree(response.contentAsString)
            body["inSoundeo"]["id"].asString() shouldBe inSoundeoId
            body["inSoundeo"].get("name").isNull shouldBe true
            body["inSoundeo"].get("trackCount").isNull shouldBe true
        }

        it("returns 401 unauthenticated") {
            every { checker.config() } throws UnauthenticatedException()

            val response = harness.mockMvc.perform(get("/soundeo/config"))
                .andReturn().response

            response.status shouldBe 401
            val body = harness.mapper.readTree(response.contentAsString)
            body["title"].asString() shouldBe "Unauthenticated"
            body["code"].asString() shouldBe "unauthenticated"
        }

        it("returns 403 insufficient_scope with a bounded code") {
            every { checker.config() } throws InsufficientScopeException()

            val response = harness.mockMvc.perform(get("/soundeo/config"))
                .andReturn().response

            response.status shouldBe 403
            val body = harness.mapper.readTree(response.contentAsString)
            body["title"].asString() shouldBe "Insufficient Scope"
            body["detail"].asString() shouldBe "The Spotify connection is missing required scopes."
            body["code"].asString() shouldBe "insufficient_scope"
        }
    }

    describe("GET /soundeo/playlist/{playlistId}") {

        it("returns the live-resolved name and track count") {
            every { checker.lookupPlaylist(sourceId) } returns
                PlaylistSummary(sourceId, "pick", 132)

            val response = harness.mockMvc.perform(get("/soundeo/playlist/$sourceId"))
                .andReturn().response

            response.status shouldBe 200
            val body = harness.mapper.readTree(response.contentAsString)
            body["id"].asString() shouldBe sourceId
            body["name"].asString() shouldBe "pick"
            body["trackCount"].asInt() shouldBe 132
        }

        it("returns 404 resource_not_found when the playlist is not found or inaccessible") {
            every { checker.lookupPlaylist(sourceId) } throws ResourceNotFoundException()

            val response = harness.mockMvc.perform(get("/soundeo/playlist/$sourceId"))
                .andReturn().response

            response.status shouldBe 404
            val body = harness.mapper.readTree(response.contentAsString)
            body["code"].asString() shouldBe "resource_not_found"
        }

        it("returns 400 invalid_argument carrying the field for a malformed id") {
            every { checker.lookupPlaylist("bad") } throws InvalidArgumentException(field = "playlistId")

            val response = harness.mockMvc.perform(get("/soundeo/playlist/bad"))
                .andReturn().response

            response.status shouldBe 400
            val body = harness.mapper.readTree(response.contentAsString)
            body["code"].asString() shouldBe "invalid_argument"
            body["field"].asString() shouldBe "playlistId"
        }

        it("returns 401 unauthenticated and 403 insufficient_scope through the boundary") {
            every { checker.lookupPlaylist(sourceId) } throws UnauthenticatedException()
            harness.mockMvc.perform(get("/soundeo/playlist/$sourceId"))
                .andReturn().response.status shouldBe 401

            every { checker.lookupPlaylist(sourceId) } throws InsufficientScopeException()
            val response = harness.mockMvc.perform(get("/soundeo/playlist/$sourceId"))
                .andReturn().response

            response.status shouldBe 403
            harness.mapper.readTree(response.contentAsString)["code"].asString() shouldBe
                "insufficient_scope"
        }
    }

    describe("PUT /soundeo/config") {

        it("forwards the three playlist ids, saves and returns the resolved refs") {
            every {
                checker.saveConfig(sourceId, inSoundeoId, notInSoundeoId)
            } returns configured

            val response = harness.mockMvc.perform(
                put("/soundeo/config")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(saveBody(sourceId, inSoundeoId, notInSoundeoId)),
            ).andReturn().response

            response.status shouldBe 200
            val body = harness.mapper.readTree(response.contentAsString)
            body["configured"].asBoolean() shouldBe true
            body["source"]["name"].asString() shouldBe "pick"
            body["inSoundeo"]["trackCount"].asInt() shouldBe 57
            body["notInSoundeo"]["id"].asString() shouldBe notInSoundeoId
            verify(exactly = 1) {
                checker.saveConfig(sourceId, inSoundeoId, notInSoundeoId)
            }
        }

        it("returns 400 invalid_argument naming and carrying the offending field") {
            every {
                checker.saveConfig(any(), any(), any())
            } throws InvalidArgumentException(field = "inSoundeoPlaylistId")

            val response = harness.mockMvc.perform(
                put("/soundeo/config")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(saveBody(sourceId, sourceId, notInSoundeoId)),
            ).andReturn().response

            response.status shouldBe 400
            val body = harness.mapper.readTree(response.contentAsString)
            body["code"].asString() shouldBe "invalid_argument"
            body["field"].asString() shouldBe "inSoundeoPlaylistId"
        }

        it("returns 401 unauthenticated and 403 insufficient_scope") {
            every {
                checker.saveConfig(any(), any(), any())
            } throws UnauthenticatedException()
            harness.mockMvc.perform(
                put("/soundeo/config")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(saveBody("a", "b", "c")),
            ).andReturn().response.status shouldBe 401

            every {
                checker.saveConfig(any(), any(), any())
            } throws InsufficientScopeException()
            val response = harness.mockMvc.perform(
                put("/soundeo/config")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(saveBody("a", "b", "c")),
            ).andReturn().response

            response.status shouldBe 403
            harness.mapper.readTree(response.contentAsString)["code"].asString() shouldBe
                "insufficient_scope"
        }
    }

    describe("POST /soundeo/run") {

        it("returns the run counts and per-track outcomes with soundeoUrl on a match") {
            every { checker.runCheck() } returns SoundeoRunResult(
                id = 7,
                status = SoundeoRunStatus.COMPLETE,
                counts = SoundeoRunCounts(inSoundeo = 1, notInSoundeo = 1, unresolved = 1),
                outcomes = listOf(
                    SoundeoTrackOutcome(
                        spotifyId = "track-in",
                        name = "One Night",
                        artists = listOf("Technogen"),
                        outcome = SoundeoOutcome.IN_SOUNDEO,
                        soundeoUrl = "https://soundeo.com/track/1.html",
                        reason = null,
                    ),
                    SoundeoTrackOutcome(
                        spotifyId = "track-out",
                        name = "Missing",
                        artists = listOf("Someone"),
                        outcome = SoundeoOutcome.NOT_IN_SOUNDEO,
                        soundeoUrl = null,
                        reason = null,
                    ),
                    SoundeoTrackOutcome(
                        spotifyId = "track-unresolved",
                        name = "Broken",
                        artists = listOf("Another"),
                        outcome = SoundeoOutcome.UNRESOLVED,
                        soundeoUrl = null,
                        reason = "unparseable_page",
                    ),
                ),
            )

            val response = harness.mockMvc.perform(post("/soundeo/run"))
                .andReturn().response

            response.status shouldBe 200
            val body = harness.mapper.readTree(response.contentAsString)
            body["id"].asInt() shouldBe 7
            body["status"].asString() shouldBe "complete"
            body["counts"]["inSoundeo"].asInt() shouldBe 1
            body["counts"]["notInSoundeo"].asInt() shouldBe 1
            body["counts"]["unresolved"].asInt() shouldBe 1
            body["outcomes"].size() shouldBe 3
            val matched = body["outcomes"][0]
            matched["spotifyId"].asString() shouldBe "track-in"
            matched["name"].asString() shouldBe "One Night"
            matched["artists"][0].asString() shouldBe "Technogen"
            matched["outcome"].asString() shouldBe "in_soundeo"
            matched["soundeoUrl"].asString() shouldBe "https://soundeo.com/track/1.html"
            matched.get("reason").isNull shouldBe true
            body["outcomes"][1]["outcome"].asString() shouldBe "not_in_soundeo"
            body["outcomes"][1].get("soundeoUrl").isNull shouldBe true
            val unresolved = body["outcomes"][2]
            unresolved["outcome"].asString() shouldBe "unresolved"
            unresolved["reason"].asString() shouldBe "unparseable_page"
        }

        it("returns the bounded failures for conflict, unconfigured, missing scope, auth and Soundeo") {
            every { checker.runCheck() } throws ConflictException()
            harness.mockMvc.perform(post("/soundeo/run")).andReturn().response.status shouldBe 409

            every { checker.runCheck() } throws SoundeoNotConfiguredException()
            val unconfigured = harness.mockMvc.perform(post("/soundeo/run")).andReturn().response
            unconfigured.status shouldBe 409
            harness.mapper.readTree(unconfigured.contentAsString)["code"].asString() shouldBe
                "soundeo_not_configured"

            every { checker.runCheck() } throws InsufficientScopeException()
            val scope = harness.mockMvc.perform(post("/soundeo/run")).andReturn().response
            scope.status shouldBe 403
            harness.mapper.readTree(scope.contentAsString)["code"].asString() shouldBe
                "insufficient_scope"

            every { checker.runCheck() } throws UnauthenticatedException()
            harness.mockMvc.perform(post("/soundeo/run")).andReturn().response.status shouldBe 401

            every { checker.runCheck() } throws SoundeoUnavailableException()
            val unavailable = harness.mockMvc.perform(post("/soundeo/run")).andReturn().response
            unavailable.status shouldBe 502
            harness.mapper.readTree(unavailable.contentAsString)["code"].asString() shouldBe
                "soundeo_unavailable"
        }
    }

    describe("GET /soundeo/run/latest") {

        it("returns the latest run wrapper and null run when none exists") {
            every { checker.latestRun() } returns null
            val empty = harness.mockMvc.perform(get("/soundeo/run/latest")).andReturn().response
            empty.status shouldBe 200
            harness.mapper.readTree(empty.contentAsString).get("run").isNull shouldBe true

            every { checker.latestRun() } returns SoundeoRunResult(
                id = 3,
                status = SoundeoRunStatus.COMPLETE,
                counts = SoundeoRunCounts(inSoundeo = 1, notInSoundeo = 0, unresolved = 0),
                outcomes = listOf(
                    SoundeoTrackOutcome(
                        spotifyId = "track-in",
                        name = "One Night",
                        artists = listOf("Technogen"),
                        outcome = SoundeoOutcome.IN_SOUNDEO,
                        soundeoUrl = "https://soundeo.com/track/1.html",
                        reason = null,
                    ),
                ),
            )
            val response = harness.mockMvc.perform(get("/soundeo/run/latest")).andReturn().response
            response.status shouldBe 200
            val run = harness.mapper.readTree(response.contentAsString)["run"]
            run["id"].asInt() shouldBe 3
            run["outcomes"][0]["outcome"].asString() shouldBe "in_soundeo"
        }

        it("returns 401 unauthenticated and 403 insufficient_scope through the boundary") {
            every { checker.latestRun() } throws UnauthenticatedException()
            harness.mockMvc.perform(get("/soundeo/run/latest")).andReturn().response.status shouldBe 401

            every { checker.latestRun() } throws InsufficientScopeException()
            val response = harness.mockMvc.perform(get("/soundeo/run/latest")).andReturn().response
            response.status shouldBe 403
            harness.mapper.readTree(response.contentAsString)["code"].asString() shouldBe
                "insufficient_scope"
        }
    }
})

private fun saveBody(source: String, inSoundeo: String, notInSoundeo: String): String =
    """
    {
      "sourcePlaylistId": "$source",
      "inSoundeoPlaylistId": "$inSoundeo",
      "notInSoundeoPlaylistId": "$notInSoundeo"
    }
    """.trimIndent()

private class SoundeoHarness(val mockMvc: MockMvc, val mapper: JsonMapper)

private fun harness(checker: SoundeoChecker): SoundeoHarness {
    val mapper: JsonMapper = JsonMapper.builder()
        .addModule(KotlinModule.Builder().build())
        .addMixIn(ProblemDetail::class.java, ProblemDetailJacksonMixin::class.java)
        .build()
    val mockMvc = MockMvcBuilders.standaloneSetup(SoundeoController(checker))
        .setControllerAdvice(ProblemDetailsAdvice())
        .setMessageConverters(JacksonJsonHttpMessageConverter(mapper))
        .build()
    return SoundeoHarness(mockMvc, mapper)
}
