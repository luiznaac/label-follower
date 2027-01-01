package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.PlaylistRef
import com.rafaelfo.labelfollower.models.SoundeoConfig
import com.rafaelfo.labelfollower.usecases.error.InsufficientScopeException
import com.rafaelfo.labelfollower.usecases.error.InvalidArgumentException
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import com.rafaelfo.labelfollower.usecases.error.UnauthenticatedException
import com.rafaelfo.labelfollower.usecases.error.UpstreamErrorException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify

class SoundeoCheckerTest : StringSpec({

    val authGateway = mockk<AuthGateway>()
    val userInfoGateway = mockk<UserInfoGateway>()
    val configStore = mockk<SoundeoConfigStore>()
    val checker = SoundeoChecker(authGateway, userInfoGateway, configStore)

    val sourceId = "4pX2kL9sQe7mN1vT8wYb3C"
    val inId = "7rB5nM3dF6hJ2kP9xQwZ4e"
    val notInId = "2sW8cV4gT1yH6uJ3zXaN7m"

    val sourceRef = PlaylistRef(sourceId, "pick", 132)
    val inRef = PlaylistRef(inId, "in soundeo", 57)
    val notInRef = PlaylistRef(notInId, "not in soundeo", 75)

    beforeTest {
        every { authGateway.isConnected() } returns true
        every { authGateway.getFreshAccessToken() } returns "token"
        every { authGateway.hasPlaylistReadScopes() } returns true
        every { configStore.find() } returns null
        every { configStore.save(any()) } returns Unit
    }

    afterTest {
        clearMocks(authGateway, userInfoGateway, configStore)
    }

    "returns an unconfigured view without inventing defaults or calling Spotify" {
        val view = checker.getConfig()

        view shouldBe SoundeoConfigView(
            configured = false,
            source = null,
            inSoundeo = null,
            notInSoundeo = null,
        )
        verify(exactly = 0) { userInfoGateway.findPlaylist(any()) }
    }

    "rejects config reads when unauthenticated or missing the playlist read scopes" {
        every { authGateway.isConnected() } returns false
        shouldThrow<UnauthenticatedException> { checker.getConfig() }

        every { authGateway.isConnected() } returns true
        every { authGateway.hasPlaylistReadScopes() } returns false
        shouldThrow<InsufficientScopeException> { checker.getConfig() }

        verify(exactly = 0) { configStore.find() }
        verify(exactly = 0) { userInfoGateway.findPlaylist(any()) }
    }

    "resolves configured playlist refs live and keeps the id with nulls when one fails" {
        every { configStore.find() } returns SoundeoConfig(sourceId, inId, notInId)
        every { userInfoGateway.findPlaylist(sourceId) } returns sourceRef
        every { userInfoGateway.findPlaylist(inId) } throws ResourceNotFoundException()
        every { userInfoGateway.findPlaylist(notInId) } returns notInRef

        val view = checker.getConfig()

        view shouldBe SoundeoConfigView(
            configured = true,
            source = SoundeoPlaylistView(sourceId, "pick", 132),
            inSoundeo = SoundeoPlaylistView(inId, null, null),
            notInSoundeo = SoundeoPlaylistView(notInId, "not in soundeo", 75),
        )
    }

    "keeps the id with nulls when a stored playlist lookup fails upstream" {
        every { configStore.find() } returns SoundeoConfig(sourceId, inId, notInId)
        every { userInfoGateway.findPlaylist(sourceId) } throws UpstreamErrorException()
        every { userInfoGateway.findPlaylist(inId) } returns inRef
        every { userInfoGateway.findPlaylist(notInId) } returns notInRef

        val view = checker.getConfig()

        view.source shouldBe SoundeoPlaylistView(sourceId, null, null)
        view.inSoundeo shouldBe SoundeoPlaylistView(inId, "in soundeo", 57)
    }

    "looks up a playlist live and rejects a malformed id or missing access" {
        every { userInfoGateway.findPlaylist(sourceId) } returns sourceRef

        checker.lookupPlaylist(sourceId) shouldBe sourceRef

        shouldThrow<InvalidArgumentException> { checker.lookupPlaylist("not-an-id") }

        every { authGateway.hasPlaylistReadScopes() } returns false
        shouldThrow<InsufficientScopeException> { checker.lookupPlaylist(sourceId) }
        verify(exactly = 1) { userInfoGateway.findPlaylist(sourceId) }
    }

    "propagates not found from a live lookup" {
        every { userInfoGateway.findPlaylist(sourceId) } throws ResourceNotFoundException()

        shouldThrow<ResourceNotFoundException> { checker.lookupPlaylist(sourceId) }
    }

    "saves three resolved distinct playlists and returns the resolved refs" {
        every { userInfoGateway.findPlaylist(sourceId) } returns sourceRef
        every { userInfoGateway.findPlaylist(inId) } returns inRef
        every { userInfoGateway.findPlaylist(notInId) } returns notInRef
        val saved = slot<SoundeoConfig>()
        every { configStore.save(capture(saved)) } returns Unit

        val view = checker.saveConfig(
            SoundeoConfigCommand(sourceId, inId, notInId),
        )

        saved.captured shouldBe SoundeoConfig(sourceId, inId, notInId)
        view shouldBe SoundeoConfigView(
            configured = true,
            source = SoundeoPlaylistView(sourceId, "pick", 132),
            inSoundeo = SoundeoPlaylistView(inId, "in soundeo", 57),
            notInSoundeo = SoundeoPlaylistView(notInId, "not in soundeo", 75),
        )
    }

    "rejects a malformed id and names the offending field" {
        val exception = shouldThrow<InvalidArgumentException> {
            checker.saveConfig(SoundeoConfigCommand("bad-id", inId, notInId))
        }

        exception.field shouldBe "sourcePlaylistId"
        verify(exactly = 0) { configStore.save(any()) }
    }

    "rejects duplicate ids and names the offending field before any lookup" {
        val inSoundeoDuplicate = shouldThrow<InvalidArgumentException> {
            checker.saveConfig(SoundeoConfigCommand(sourceId, sourceId, notInId))
        }
        inSoundeoDuplicate.field shouldBe "inSoundeoPlaylistId"

        val notInDuplicate = shouldThrow<InvalidArgumentException> {
            checker.saveConfig(SoundeoConfigCommand(sourceId, inId, sourceId))
        }
        notInDuplicate.field shouldBe "notInSoundeoPlaylistId"

        verify(exactly = 0) { userInfoGateway.findPlaylist(any()) }
        verify(exactly = 0) { configStore.save(any()) }
    }

    "rejects a playlist that does not resolve and names the offending field" {
        every { userInfoGateway.findPlaylist(sourceId) } returns sourceRef
        every { userInfoGateway.findPlaylist(inId) } throws ResourceNotFoundException()

        val exception = shouldThrow<InvalidArgumentException> {
            checker.saveConfig(SoundeoConfigCommand(sourceId, inId, notInId))
        }

        exception.field shouldBe "inSoundeoPlaylistId"
        verify(exactly = 0) { configStore.save(any()) }
    }

    "rejects config writes when unauthenticated or missing the playlist read scopes" {
        every { authGateway.isConnected() } returns false
        shouldThrow<UnauthenticatedException> {
            checker.saveConfig(SoundeoConfigCommand(sourceId, inId, notInId))
        }

        every { authGateway.isConnected() } returns true
        every { authGateway.hasPlaylistReadScopes() } returns false
        shouldThrow<InsufficientScopeException> {
            checker.saveConfig(SoundeoConfigCommand(sourceId, inId, notInId))
        }

        verify(exactly = 0) { configStore.save(any()) }
    }
})
