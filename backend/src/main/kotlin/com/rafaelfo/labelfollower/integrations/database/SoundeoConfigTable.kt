package com.rafaelfo.labelfollower.integrations.database

import org.jetbrains.exposed.v1.core.dao.id.IntIdTable
import org.jetbrains.exposed.v1.javatime.datetime

// The single row holding the three configured Soundeo check playlist ids. There is no default
// row: an empty table means unconfigured.
object SoundeoConfigTable : IntIdTable("soundeo_config") {
    val sourcePlaylistId = varchar("source_playlist_id", 64)
    val inSoundeoPlaylistId = varchar("in_soundeo_playlist_id", 64)
    val notInSoundeoPlaylistId = varchar("not_in_soundeo_playlist_id", 64)
    val createdAt = datetime("created_at")
    val updatedAt = datetime("updated_at")
}
