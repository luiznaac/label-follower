package com.rafaelfo.labelfollower.integrations.database

import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.dao.id.IntIdTable
import org.jetbrains.exposed.v1.dao.IntEntity
import org.jetbrains.exposed.v1.dao.IntEntityClass
import org.jetbrains.exposed.v1.javatime.datetime

object SoundeoConfigTable : IntIdTable("soundeo_config") {
    val sourcePlaylistId = varchar("source_playlist_id", 64)
    val inSoundeoPlaylistId = varchar("in_soundeo_playlist_id", 64)
    val notInSoundeoPlaylistId = varchar("not_in_soundeo_playlist_id", 64)
    val createdAt = datetime("created_at")
    val updatedAt = datetime("updated_at")
}

class SoundeoConfigEntity(id: EntityID<Int>) : IntEntity(id) {
    companion object : IntEntityClass<SoundeoConfigEntity>(SoundeoConfigTable)

    var sourcePlaylistId by SoundeoConfigTable.sourcePlaylistId
    var inSoundeoPlaylistId by SoundeoConfigTable.inSoundeoPlaylistId
    var notInSoundeoPlaylistId by SoundeoConfigTable.notInSoundeoPlaylistId
    var createdAt by SoundeoConfigTable.createdAt
    var updatedAt by SoundeoConfigTable.updatedAt
}
