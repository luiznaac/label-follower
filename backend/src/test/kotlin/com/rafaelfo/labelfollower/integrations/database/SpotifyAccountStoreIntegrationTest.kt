package com.rafaelfo.labelfollower.integrations.database

import com.rafaelfo.labelfollower.integration.IntegrationTest
import com.rafaelfo.labelfollower.integration.getBean
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

@Tags("integration")
@IntegrationTest
class SpotifyAccountStoreIntegrationTest : StringSpec({

    "replace leaves exactly one account row when connecting a different account" {
        val store = getBean<SpotifyAccountStore>()
        store.replace(
            StoredSpotifyAccount(
                spotifyUserId = "user-1",
                refreshToken = "refresh-1",
                scopes = "scope-1",
            )
        )

        store.replace(
            StoredSpotifyAccount(
                spotifyUserId = "user-2",
                refreshToken = "refresh-2",
                scopes = "scope-2",
            )
        )

        store.find() shouldBe StoredSpotifyAccount(
            spotifyUserId = "user-2",
            refreshToken = "refresh-2",
            scopes = "scope-2",
        )
        transaction { SpotifyAccountEntity.all().count() } shouldBe 1
    }

    "same-account reconnect updates the row in place" {
        val store = getBean<SpotifyAccountStore>()
        store.replace(
            StoredSpotifyAccount(
                spotifyUserId = "user-1",
                refreshToken = "refresh-1",
                scopes = "scope-1",
            )
        )
        val original = transaction {
            val entity = SpotifyAccountEntity.all().single()
            entity.id.value to entity.createdAt
        }

        store.replace(
            StoredSpotifyAccount(
                spotifyUserId = "user-1",
                refreshToken = "refresh-2",
                scopes = "scope-2",
            )
        )

        val updated = transaction {
            val entity = SpotifyAccountEntity.all().single()
            entity.id.value to entity.createdAt
        }
        updated.first shouldBe original.first
        updated.second shouldBe original.second
        store.find() shouldBe StoredSpotifyAccount(
            spotifyUserId = "user-1",
            refreshToken = "refresh-2",
            scopes = "scope-2",
        )
    }

    "updateRefreshToken persists a rotated token and delete removes the row" {
        val store = getBean<SpotifyAccountStore>()
        store.replace(
            StoredSpotifyAccount(
                spotifyUserId = "user-1",
                refreshToken = "refresh-1",
                scopes = "scope-1",
            )
        )

        store.updateRefreshToken("user-1", "refresh-2")

        store.find()?.refreshToken shouldBe "refresh-2"
        store.delete()
        store.find() shouldBe null
    }
})
