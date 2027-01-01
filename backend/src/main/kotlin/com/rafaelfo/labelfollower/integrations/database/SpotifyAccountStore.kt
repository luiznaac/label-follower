package com.rafaelfo.labelfollower.integrations.database

import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.LocalDateTime

data class StoredSpotifyAccount(
    val spotifyUserId: String,
    val refreshToken: String,
    val scopes: String,
)

interface SpotifyAccountStore {

    fun find(): StoredSpotifyAccount?

    fun replace(account: StoredSpotifyAccount)

    fun updateRefreshToken(spotifyUserId: String, refreshToken: String)

    fun delete()
}

@Component
class ExposedSpotifyAccountStore(
    private val clock: Clock,
) : SpotifyAccountStore {

    override fun find(): StoredSpotifyAccount? = transaction {
        SpotifyAccountEntity.all().firstOrNull()?.toStoredAccount()
    }

    override fun replace(account: StoredSpotifyAccount) {
        transaction {
            val now = LocalDateTime.now(clock)
            val stale = SpotifyAccountEntity.all()
                .filter { it.spotifyUserId != account.spotifyUserId }
            for (entity in stale) {
                entity.delete()
            }
            val existing = SpotifyAccountEntity
                .find { SpotifyAccountTable.spotifyUserId eq account.spotifyUserId }
                .firstOrNull()
            if (existing != null) {
                existing.refreshToken = account.refreshToken
                existing.scopes = account.scopes
                existing.updatedAt = now
            } else {
                SpotifyAccountEntity.new {
                    spotifyUserId = account.spotifyUserId
                    refreshToken = account.refreshToken
                    scopes = account.scopes
                    createdAt = now
                    updatedAt = now
                }
            }
        }
    }

    override fun updateRefreshToken(spotifyUserId: String, refreshToken: String) {
        transaction {
            val existing = SpotifyAccountEntity
                .find { SpotifyAccountTable.spotifyUserId eq spotifyUserId }
                .firstOrNull()
                ?: error("Spotify account row missing while persisting a rotated refresh token")
            existing.refreshToken = refreshToken
            existing.updatedAt = LocalDateTime.now(clock)
        }
    }

    override fun delete() {
        transaction {
            for (entity in SpotifyAccountEntity.all()) {
                entity.delete()
            }
        }
    }
}

private fun SpotifyAccountEntity.toStoredAccount() = StoredSpotifyAccount(
    spotifyUserId = spotifyUserId,
    refreshToken = refreshToken,
    scopes = scopes,
)
