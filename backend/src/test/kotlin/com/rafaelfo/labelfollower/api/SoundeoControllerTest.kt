package com.rafaelfo.labelfollower.api

import com.rafaelfo.labelfollower.models.PlaylistRef
import com.rafaelfo.labelfollower.usecases.SoundeoChecker
import com.rafaelfo.labelfollower.usecases.SoundeoConfigCommand
import com.rafaelfo.labelfollower.usecases.SoundeoConfigView
import com.rafaelfo.labelfollower.usecases.SoundeoPlaylistView
import com.rafaelfo.labelfollower.usecases.error.InsufficientScopeException
import com.rafaelfo.labelfollower.usecases.error.InvalidArgumentException
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule

class SoundeoControllerTest : DescribeSpec({

    describe("the soundeo config endpoints") {

        val checker = mockk<SoundeoChecker>()
        val harness = harness(checker)
        val sourceId = "4pX2kL9sQe7mN1vT8wYb3C"
        val inId = "7rB5nM3dF6hJ2kP9xQwZ4e"
        val notInId = "2sW8cV4gT1yH6uJ3zXaN7m"
        val configured = SoundeoConfigView(
            configured = true,
            source = SoundeoPlaylistView(sourceId, "pick", 132),
            inSoundeo = SoundeoPlaylistView(inId, "in soundeo", 57),
            notInSoundeo = SoundeoPlaylistView(notInId, "not in soundeo", 75),
        )

        afterTest { clearMocks(checker) }

        it("returns the unconfigured shape with null refs") {
            every { checker.getConfig() } returns SoundeoConfigView(false, null, null, null)

            val response = harness.mockMvc.perform(get("/soundeo/config"))
                .andReturn().response

            response.status shouldBe 200
            val body = harness.mapper.readTree(response.contentAsString)
            body["configured"].asBoolean() shouldBe false
            body.get("source").isNull shouldBe true
            body.get("inSoundeo").isNull shouldBe true
            body.get("notInSoundeo").isNull shouldBe true
        }

        it("returns resolved refs and keeps a failed stored lookup with null name and count") {
            every { checker.getConfig() } returns configured.copy(
                inSoundeo = SoundeoPlaylistView(inId, null, null),
            )

            val response = harness.mockMvc.perform(get("/soundeo/config"))
                .andReturn().response

            response.status shouldBe 200
            val body = harness.mapper.readTree(response.contentAsString)
            body["configured"].asBoolean() shouldBe true
            body["source"]["id"].asText() shouldBe sourceId
            body["source"]["name"].asText() shouldBe "pick"
            body["source"]["trackCount"].asInt() shouldBe 132
            body["inSoundeo"]["id"].asText() shouldBe inId
            body["inSoundeo"]["name"].isNull shouldBe true
            body["inSoundeo"]["trackCount"].isNull shouldBe true
            body["notInSoundeo"]["name"].asText() shouldBe "not in soundeo"
        }

        it("returns a live playlist lookup") {
            every { checker.lookupPlaylist(sourceId) } returns PlaylistRef(sourceId, "pick", 132)

            val response = harness.mockMvc.perform(get("/soundeo/playlist/$sourceId"))
                .andReturn().response

            response.status shouldBe 200
            val body = harness.mapper.readTree(response.contentAsString)
            body["id"].asText() shouldBe sourceId
            body["name"].asText() shouldBe "pick"
            body["trackCount"].asInt() shouldBe 132
        }

        it("saves the three playlist ids through the usecase and returns the resolved refs") {
            every { checker.saveConfig(any()) } returns configured

            val response = harness.mockMvc.perform(
                put("/soundeo/config")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """{"sourcePlaylistId":"$sourceId","inSoundeoPlaylistId":"$inId",""" +
                            """"notInSoundeoPlaylistId":"$notInId"}""",
                    ),
            ).andReturn().response

            response.status shouldBe 200
            val body = harness.mapper.readTree(response.contentAsString)
            body["configured"].asBoolean() shouldBe true
            body["source"]["name"].asText() shouldBe "pick"
            verify(exactly = 1) {
                checker.saveConfig(
                    SoundeoConfigCommand(
                        sourcePlaylistId = sourceId,
                        inSoundeoPlaylistId = inId,
                        notInSoundeoPlaylistId = notInId,
                    ),
                )
            }
        }

        it("maps a malformed field to 400 invalid_argument naming the field") {
            every { checker.saveConfig(any()) } throws
                InvalidArgumentException(field = "sourcePlaylistId")

            val response = harness.mockMvc.perform(
                put("/soundeo/config")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """{"sourcePlaylistId":"bad","inSoundeoPlaylistId":"$inId",""" +
                            """"notInSoundeoPlaylistId":"$notInId"}""",
                    ),
            ).andReturn().response

            response.status shouldBe 400
            response.contentType shouldBe MediaType.APPLICATION_PROBLEM_JSON_VALUE
            val body = harness.mapper.readTree(response.contentAsString)
            body["title"].asText() shouldBe "Invalid Argument"
            body["code"].asText() shouldBe "invalid_argument"
            body["detail"].asText() shouldBe
                "The request contains an invalid argument. Invalid field: sourcePlaylistId."
        }

        it("maps unauthenticated, insufficient scope and not found to their bounded problem bodies") {
            every { checker.lookupPlaylist(sourceId) } throws UnauthenticatedException()
            every { checker.getConfig() } throws InsufficientScopeException()
            every { checker.lookupPlaylist(inId) } throws ResourceNotFoundException()

            val unauthenticated = harness.mockMvc.perform(get("/soundeo/playlist/$sourceId"))
                .andReturn().response
            unauthenticated.status shouldBe 401
            harness.mapper.readTree(unauthenticated.contentAsString)["code"].asText() shouldBe
                "unauthenticated"

            val insufficient = harness.mockMvc.perform(get("/soundeo/config"))
                .andReturn().response
            insufficient.status shouldBe 403
            val insufficientBody = harness.mapper.readTree(insufficient.contentAsString)
            insufficientBody["code"].asText() shouldBe "insufficient_scope"
            insufficientBody["detail"].asText() shouldBe
                "The Spotify authorization is missing the required playlist read scopes."

            val notFound = harness.mockMvc.perform(get("/soundeo/playlist/$inId"))
                .andReturn().response
            notFound.status shouldBe 404
            harness.mapper.readTree(notFound.contentAsString)["code"].asText() shouldBe
                "resource_not_found"
        }
    }
})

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
