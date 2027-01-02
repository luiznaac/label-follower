package com.rafaelfo.labelfollower.api

import com.rafaelfo.labelfollower.models.Album
import com.rafaelfo.labelfollower.models.CatalogInterval
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.models.TrackLookup
import com.rafaelfo.labelfollower.usecases.ExternalInfoGateway
import com.rafaelfo.labelfollower.usecases.LabelIntrospector
import com.rafaelfo.labelfollower.usecases.TrackFinder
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

private const val CANONICAL_ISRC = "USRC11700001"

class IsrcEndpointsTest : DescribeSpec({

    describe("the ISRC endpoints") {

        val trackFinder = mockk<TrackFinder>()
        val labelIntrospector = mockk<LabelIntrospector>()
        val harness = harness(trackFinder, labelIntrospector)
        val track = Track(name = "Track 1", isrc = CANONICAL_ISRC, spotifyId = "spotify-1")
        val lookup = TrackLookup(track = track, label = Label.seed("Label 1"))

        beforeTest {
            every { trackFinder.findBy(any<String>()) } returns track
            every { trackFinder.findWithLabelBy(any<String>()) } returns lookup
            every { labelIntrospector.introspectFrom(lookup) } returns setOf(track)
            every { labelIntrospector.discoverNewTracksFrom(lookup) } returns setOf(track)
        }

        afterTest {
            clearMocks(trackFinder, labelIntrospector)
        }

        it("rejects a malformed ISRC on every endpoint with 400 invalid_argument") {
            val endpoints = listOf(
                { harness.mockMvc.perform(get("/track/NOT-AN-ISRC")).andReturn().response },
                { harness.mockMvc.perform(get("/introspect/fromTrack/NOT-AN-ISRC")).andReturn().response },
                { harness.mockMvc.perform(post("/introspect/newTracks/NOT-AN-ISRC")).andReturn().response },
            )
            val paths = listOf(
                "/track/NOT-AN-ISRC",
                "/introspect/fromTrack/NOT-AN-ISRC",
                "/introspect/newTracks/NOT-AN-ISRC",
            )

            for ((call, path) in endpoints.zip(paths)) {
                val response = call()

                response.status shouldBe 400
                response.contentType shouldBe MediaType.APPLICATION_PROBLEM_JSON_VALUE
                val body = harness.mapper.readTree(response.contentAsString)
                body["type"].asString() shouldBe "about:blank"
                body["title"].asString() shouldBe "Invalid Argument"
                body["status"].asInt() shouldBe 400
                body["detail"].asString() shouldBe "The request contains an invalid argument."
                body["instance"].asString() shouldBe path
                body["code"].asString() shouldBe "invalid_argument"
            }
            verify(exactly = 0) { trackFinder.findBy(any<String>()) }
            verify(exactly = 0) { trackFinder.findWithLabelBy(any<String>()) }
        }

        it("normalizes a well-formed ISRC before delegating on every endpoint") {
            val raw = "ISRC-us-rc1-17-00001"

            harness.mockMvc.perform(get("/track/$raw")).andReturn().response.status shouldBe 200
            harness.mockMvc.perform(get("/introspect/fromTrack/$raw")).andReturn().response.status shouldBe 200
            harness.mockMvc.perform(post("/introspect/newTracks/$raw")).andReturn().response.status shouldBe 200

            verify(exactly = 1) { trackFinder.findBy(CANONICAL_ISRC) }
            verify(exactly = 2) { trackFinder.findWithLabelBy(CANONICAL_ISRC) }
        }

        it("passes the single track lookup with label evidence to introspect and discover") {
            harness.mockMvc.perform(get("/introspect/fromTrack/$CANONICAL_ISRC"))
                .andReturn().response.status shouldBe 200
            harness.mockMvc.perform(post("/introspect/newTracks/$CANONICAL_ISRC"))
                .andReturn().response.status shouldBe 200

            verify(exactly = 1) { labelIntrospector.introspectFrom(lookup) }
            verify(exactly = 1) { labelIntrospector.discoverNewTracksFrom(lookup) }
            verify(exactly = 0) { trackFinder.findBy(any<String>()) }
        }
    }

    describe("an unknown well-formed ISRC") {

        val trackFinder = TrackFinder(
            object : ExternalInfoGateway {
                override fun findTrackBy(isrc: String): TrackLookup? = null

                override fun findTrackBySpotifyId(spotifyId: String): TrackLookup? = null

                override fun searchAlbums(label: Label, interval: CatalogInterval): Set<Album> =
                    emptySet()

                override fun getAlbumsByArtists(artistIds: Set<String>, interval: CatalogInterval): Set<Album> =
                    emptySet()
            },
        )
        val labelIntrospector = mockk<LabelIntrospector>()
        val harness = harness(trackFinder, labelIntrospector)

        it("returns 404 resource_not_found on every endpoint") {
            val endpoints = listOf(
                { harness.mockMvc.perform(get("/track/USXXX9900001")).andReturn().response },
                { harness.mockMvc.perform(get("/introspect/fromTrack/USXXX9900001")).andReturn().response },
                { harness.mockMvc.perform(post("/introspect/newTracks/USXXX9900001")).andReturn().response },
            )
            val paths = listOf(
                "/track/USXXX9900001",
                "/introspect/fromTrack/USXXX9900001",
                "/introspect/newTracks/USXXX9900001",
            )

            for ((call, path) in endpoints.zip(paths)) {
                val response = call()

                response.status shouldBe 404
                response.contentType shouldBe MediaType.APPLICATION_PROBLEM_JSON_VALUE
                val body = harness.mapper.readTree(response.contentAsString)
                body["type"].asString() shouldBe "about:blank"
                body["title"].asString() shouldBe "Resource Not Found"
                body["status"].asInt() shouldBe 404
                body["detail"].asString() shouldBe "The requested resource was not found."
                body["instance"].asString() shouldBe path
                body["code"].asString() shouldBe "resource_not_found"
            }
        }
    }
})

private class IsrcEndpointHarness(val mockMvc: MockMvc, val mapper: JsonMapper)

private fun harness(
    trackFinder: TrackFinder,
    labelIntrospector: LabelIntrospector,
): IsrcEndpointHarness {
    val mapper: JsonMapper = JsonMapper.builder()
        .addModule(KotlinModule.Builder().build())
        .addMixIn(ProblemDetail::class.java, ProblemDetailJacksonMixin::class.java)
        .build()
    val mockMvc = MockMvcBuilders.standaloneSetup(
        TrackController(trackFinder),
        IntrospectController(trackFinder, labelIntrospector),
    )
        .setControllerAdvice(ProblemDetailsAdvice())
        .setMessageConverters(JacksonJsonHttpMessageConverter(mapper))
        .build()
    return IsrcEndpointHarness(mockMvc, mapper)
}
