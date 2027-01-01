package com.rafaelfo.labelfollower.api

import com.rafaelfo.labelfollower.usecases.AuthGateway
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.springframework.http.MediaType
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule

class AuthControllerTest : StringSpec({

    "reports the connected status and read-scope availability through the generic auth port" {
        val gateway = FakeAuthGateway(connected = true, hasPlaylistReadScopes = true)
        val mockMvc = mockMvc(gateway)

        mockMvc.perform(get("/auth/spotify/status"))
            .andExpect(status().isOk)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(content().json("""{"connected":true,"hasPlaylistReadScopes":true}"""))
    }

    "reports connected without the playlist read scopes when the grant lacks them" {
        val gateway = FakeAuthGateway(connected = true, hasPlaylistReadScopes = false)
        val mockMvc = mockMvc(gateway)

        mockMvc.perform(get("/auth/spotify/status"))
            .andExpect(status().isOk)
            .andExpect(content().json("""{"connected":true,"hasPlaylistReadScopes":false}"""))
    }

    "reports disconnected status through the generic auth port" {
        val gateway = FakeAuthGateway(connected = false)
        val mockMvc = mockMvc(gateway)

        mockMvc.perform(get("/auth/spotify/status"))
            .andExpect(status().isOk)
            .andExpect(content().json("""{"connected":false,"hasPlaylistReadScopes":false}"""))
    }

    "exchanges the authorization code through the generic auth port" {
        val gateway = FakeAuthGateway(connected = false)
        val mockMvc = mockMvc(gateway)

        mockMvc.perform(
            post("/auth/spotify/exchange")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"code":"the-code","redirectUri":"http://localhost/callback"}""")
        ).andExpect(status().isOk)

        gateway.connected shouldBe true
        gateway.connectCalls shouldBe listOf("the-code" to "http://localhost/callback")
    }

    "disconnects through the generic auth port" {
        val gateway = FakeAuthGateway(connected = true)
        val mockMvc = mockMvc(gateway)

        mockMvc.perform(delete("/auth/spotify"))
            .andExpect(status().isOk)

        gateway.disconnectCalls shouldBe 1
    }
})

private class FakeAuthGateway(
    connected: Boolean,
    private val hasPlaylistReadScopes: Boolean = connected,
) : AuthGateway {
    var connected: Boolean = connected
    val connectCalls = mutableListOf<Pair<String, String>>()
    var disconnectCalls: Int = 0

    override fun isConnected(): Boolean = connected

    override fun hasPlaylistReadScopes(): Boolean = connected && hasPlaylistReadScopes

    override fun connect(code: String, redirectUri: String) {
        connectCalls += code to redirectUri
        connected = true
    }

    override fun disconnect() {
        disconnectCalls++
        connected = false
    }

    override fun getFreshAccessToken(): String = "token"
}

private fun mockMvc(gateway: AuthGateway) = MockMvcBuilders
    .standaloneSetup(AuthController(gateway))
    .setMessageConverters(
        JacksonJsonHttpMessageConverter(
            JsonMapper.builder().addModule(KotlinModule.Builder().build()).build()
        )
    )
    .build()
