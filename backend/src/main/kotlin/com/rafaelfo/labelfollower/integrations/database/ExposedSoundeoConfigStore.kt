package com.rafaelfo.labelfollower.integrations.database

import com.rafaelfo.labelfollower.models.SoundeoConfig
import com.rafaelfo.labelfollower.usecases.SoundeoConfigStore
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.LocalDateTime

@Component
class ExposedSoundeoConfigStore(
    private val clock: Clock,
) : SoundeoConfigStore {

    override fun find(): SoundeoConfig? = transaction {
        SoundeoConfigEntity.all().firstOrNull()?.toModel()
    }

    override fun save(config: SoundeoConfig) {
        transaction {
            val now = LocalDateTime.now(clock)
            val existing = SoundeoConfigEntity.all().toList()
            val row = existing.firstOrNull()
            if (row != null) {
                row.sourcePlaylistId = config.sourcePlaylistId
                row.inSoundeoPlaylistId = config.inSoundeoPlaylistId
                row.notInSoundeoPlaylistId = config.notInSoundeoPlaylistId
                row.updatedAt = now
                existing.drop(1).forEach { it.delete() }
            } else {
                SoundeoConfigEntity.new {
                    sourcePlaylistId = config.sourcePlaylistId
                    inSoundeoPlaylistId = config.inSoundeoPlaylistId
                    notInSoundeoPlaylistId = config.notInSoundeoPlaylistId
                    createdAt = now
                    updatedAt = now
                }
            }
        }
    }
}

private fun SoundeoConfigEntity.toModel() = SoundeoConfig(
    sourcePlaylistId = sourcePlaylistId,
    inSoundeoPlaylistId = inSoundeoPlaylistId,
    notInSoundeoPlaylistId = notInSoundeoPlaylistId,
)
