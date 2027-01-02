package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.PlaylistSummary
import com.rafaelfo.labelfollower.models.SoundeoConfig
import com.rafaelfo.labelfollower.models.SoundeoConfigView
import com.rafaelfo.labelfollower.models.SoundeoPlaylistRef
import com.rafaelfo.labelfollower.usecases.error.InsufficientScopeException
import com.rafaelfo.labelfollower.usecases.error.InvalidArgumentException
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import com.rafaelfo.labelfollower.usecases.error.UnauthenticatedException
import com.rafaelfo.labelfollower.usecases.error.UpstreamErrorException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

class SoundeoCheckerTest : DescribeSpec({

    val store = mockk<SoundeoCheckStore>()
    val userInfoGateway = mockk<UserInfoGateway>()
    val authGateway = mockk<AuthGateway>()
    val checker = SoundeoChecker(
        soundeoCheckStore = store,
        userInfoGateway = userInfoGateway,
        authGateway = authGateway,
        catalogTrackLookup = mockk<CatalogTrackLookup>(),
        trackSearchGateway = mockk<TrackSearchGateway>(),
        soundeoCheckTelemetry = mockk<SoundeoCheckTelemetry>(),
    )

    val sourceId = "4pX2kL9sQe7mN1vT8wYb3C"
    val inSoundeoId = "7rB5nM3dF6hJ2kP9xQwZ4e"
    val notInSoundeoId = "2sW8cV4gT1yH6uJ3zXaN7m"
    val sourceSummary = PlaylistSummary(sourceId, "pick", 132)
    val inSoundeoSummary = PlaylistSummary(inSoundeoId, "in soundeo", 57)
    val notInSoundeoSummary = PlaylistSummary(notInSoundeoId, "not in soundeo", 75)

    beforeTest {
        every { authGateway.isConnected() } returns true
        every { authGateway.hasPlaylistReadScopes() } returns true
    }

    afterTest {
        clearMocks(store, userInfoGateway, authGateway)
    }

    describe("config") {

        it("returns the unconfigured shape with no defaults when no config is stored") {
            every { store.findConfig() } returns null

            checker.config() shouldBe SoundeoConfigView.unconfigured()

            verify(exactly = 0) { userInfoGateway.getPlaylist(any()) }
        }

        it("resolves the three stored playlists live") {
            every { store.findConfig() } returns SoundeoConfig(sourceId, inSoundeoId, notInSoundeoId)
            every { userInfoGateway.getPlaylist(sourceId) } returns sourceSummary
            every { userInfoGateway.getPlaylist(inSoundeoId) } returns inSoundeoSummary
            every { userInfoGateway.getPlaylist(notInSoundeoId) } returns notInSoundeoSummary

            checker.config() shouldBe SoundeoConfigView.configured(
                source = SoundeoPlaylistRef(sourceId, "pick", 132),
                inSoundeo = SoundeoPlaylistRef(inSoundeoId, "in soundeo", 57),
                notInSoundeo = SoundeoPlaylistRef(notInSoundeoId, "not in soundeo", 75),
            )
        }

        it("yields null name and count for a stored playlist that fails to resolve") {
            every { store.findConfig() } returns SoundeoConfig(sourceId, inSoundeoId, notInSoundeoId)
            every { userInfoGateway.getPlaylist(sourceId) } returns sourceSummary
            every { userInfoGateway.getPlaylist(inSoundeoId) } throws ResourceNotFoundException()
            every { userInfoGateway.getPlaylist(notInSoundeoId) } throws UpstreamErrorException()

            checker.config() shouldBe SoundeoConfigView.configured(
                source = SoundeoPlaylistRef(sourceId, "pick", 132),
                inSoundeo = SoundeoPlaylistRef(inSoundeoId, null, null),
                notInSoundeo = SoundeoPlaylistRef(notInSoundeoId, null, null),
            )
        }

        it("rejects an unauthenticated request before reading the store") {
            every { authGateway.isConnected() } returns false

            shouldThrow<UnauthenticatedException> { checker.config() }

            verify(exactly = 0) { store.findConfig() }
        }

        it("rejects a connection missing the playlist read scopes") {
            every { authGateway.hasPlaylistReadScopes() } returns false

            shouldThrow<InsufficientScopeException> { checker.config() }

            verify(exactly = 0) { store.findConfig() }
        }
    }

    describe("lookupPlaylist") {

        it("resolves a live playlist summary") {
            every { userInfoGateway.getPlaylist(sourceId) } returns sourceSummary

            checker.lookupPlaylist(sourceId) shouldBe sourceSummary
        }

        it("rejects a malformed playlist id with invalid_argument naming the field") {
            val failure = shouldThrow<InvalidArgumentException> {
                checker.lookupPlaylist("not-a-playlist-id")
            }

            failure.field shouldBe "playlistId"
            verify(exactly = 0) { userInfoGateway.getPlaylist(any()) }
        }

        it("propagates a not-found playlist as resource_not_found") {
            every { userInfoGateway.getPlaylist(sourceId) } throws ResourceNotFoundException()

            shouldThrow<ResourceNotFoundException> { checker.lookupPlaylist(sourceId) }
        }

        it("rejects an unauthenticated lookup") {
            every { authGateway.isConnected() } returns false

            shouldThrow<UnauthenticatedException> { checker.lookupPlaylist(sourceId) }
            verify(exactly = 0) { userInfoGateway.getPlaylist(any()) }
        }

        it("rejects a lookup whose connection lacks the read scopes") {
            every { authGateway.hasPlaylistReadScopes() } returns false

            shouldThrow<InsufficientScopeException> { checker.lookupPlaylist(sourceId) }
            verify(exactly = 0) { userInfoGateway.getPlaylist(any()) }
        }
    }

    describe("saveConfig") {

        it("validates all three playlists resolve, persists them and returns the resolved refs") {
            every { userInfoGateway.getPlaylist(sourceId) } returns sourceSummary
            every { userInfoGateway.getPlaylist(inSoundeoId) } returns inSoundeoSummary
            every { userInfoGateway.getPlaylist(notInSoundeoId) } returns notInSoundeoSummary
            every { store.saveConfig(SoundeoConfig(sourceId, inSoundeoId, notInSoundeoId)) } returns
                SoundeoConfig(sourceId, inSoundeoId, notInSoundeoId)

            val view = checker.saveConfig(sourceId, inSoundeoId, notInSoundeoId)

            view shouldBe SoundeoConfigView.configured(
                source = SoundeoPlaylistRef(sourceId, "pick", 132),
                inSoundeo = SoundeoPlaylistRef(inSoundeoId, "in soundeo", 57),
                notInSoundeo = SoundeoPlaylistRef(notInSoundeoId, "not in soundeo", 75),
            )
            verify(exactly = 1) {
                store.saveConfig(SoundeoConfig(sourceId, inSoundeoId, notInSoundeoId))
            }
        }

        it("rejects duplicate ids naming the offending field without touching Spotify or saving") {
            val inSoundeoDuplicate = shouldThrow<InvalidArgumentException> {
                checker.saveConfig(sourceId, sourceId, notInSoundeoId)
            }
            inSoundeoDuplicate.field shouldBe "inSoundeoPlaylistId"

            val notInSoundeoDuplicate = shouldThrow<InvalidArgumentException> {
                checker.saveConfig(sourceId, inSoundeoId, sourceId)
            }
            notInSoundeoDuplicate.field shouldBe "notInSoundeoPlaylistId"

            verify(exactly = 0) {
                userInfoGateway.getPlaylist(any())
                store.saveConfig(any())
            }
        }

        it("rejects a malformed field naming it without saving") {
            val failure = shouldThrow<InvalidArgumentException> {
                checker.saveConfig("bad", inSoundeoId, notInSoundeoId)
            }

            failure.field shouldBe "sourcePlaylistId"
            verify(exactly = 0) {
                userInfoGateway.getPlaylist(any())
                store.saveConfig(any())
            }
        }

        it("rejects a field that does not resolve naming it without saving") {
            every { userInfoGateway.getPlaylist(sourceId) } returns sourceSummary
            every { userInfoGateway.getPlaylist(inSoundeoId) } throws ResourceNotFoundException()

            val failure = shouldThrow<InvalidArgumentException> {
                checker.saveConfig(sourceId, inSoundeoId, notInSoundeoId)
            }

            failure.field shouldBe "inSoundeoPlaylistId"
            verify(exactly = 0) { store.saveConfig(any()) }
        }

        it("rejects a save without Spotify login or read scopes") {
            every { authGateway.isConnected() } returns false

            shouldThrow<UnauthenticatedException> {
                checker.saveConfig(sourceId, inSoundeoId, notInSoundeoId)
            }

            every { authGateway.isConnected() } returns true
            every { authGateway.hasPlaylistReadScopes() } returns false

            shouldThrow<InsufficientScopeException> {
                checker.saveConfig(sourceId, inSoundeoId, notInSoundeoId)
            }
            verify(exactly = 0) {
                userInfoGateway.getPlaylist(any())
                store.saveConfig(any())
            }
        }
    }
})
