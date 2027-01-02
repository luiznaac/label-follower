package com.rafaelfo.labelfollower.integrations.database

import com.rafaelfo.labelfollower.models.SoundeoConfig
import com.rafaelfo.labelfollower.usecases.SoundeoCheckStore
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.LocalDateTime

@Component
class SoundeoCheckStoreImpl(
    private val clock: Clock,
) : SoundeoCheckStore {

    override fun findConfig(): SoundeoConfig? = transaction {
        SoundeoConfigTable.selectAll()
            .map { it.toConfig() }
            .firstOrNull()
    }

    override fun saveConfig(config: SoundeoConfig): SoundeoConfig = transaction {
        val now = LocalDateTime.now(clock)
        val existingId = SoundeoConfigTable.selectAll()
            .map { it[SoundeoConfigTable.id] }
            .firstOrNull()
        if (existingId == null) {
            SoundeoConfigTable.insert {
                it[sourcePlaylistId] = config.sourcePlaylistId
                it[inSoundeoPlaylistId] = config.inSoundeoPlaylistId
                it[notInSoundeoPlaylistId] = config.notInSoundeoPlaylistId
                it[createdAt] = now
                it[updatedAt] = now
            }
        } else {
            SoundeoConfigTable.update({ SoundeoConfigTable.id eq existingId }) {
                it[sourcePlaylistId] = config.sourcePlaylistId
                it[inSoundeoPlaylistId] = config.inSoundeoPlaylistId
                it[notInSoundeoPlaylistId] = config.notInSoundeoPlaylistId
                it[updatedAt] = now
            }
        }
        config
    }

    private fun ResultRow.toConfig() = SoundeoConfig(
        sourcePlaylistId = this[SoundeoConfigTable.sourcePlaylistId],
        inSoundeoPlaylistId = this[SoundeoConfigTable.inSoundeoPlaylistId],
        notInSoundeoPlaylistId = this[SoundeoConfigTable.notInSoundeoPlaylistId],
    )
}
