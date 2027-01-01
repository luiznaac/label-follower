package com.rafaelfo.labelfollower.integrations.database

import org.jetbrains.exposed.v1.core.dao.id.IntIdTable
import org.jetbrains.exposed.v1.javatime.datetime

object PlaylistRunTable : IntIdTable("playlist_run") {
    val label = reference("label_id", LabelTable)
    val spotifyPlaylistId = varchar("spotify_playlist_id", 64)
    val status = varchar("status", 16)
    val openLabelId = integer("open_label_id").nullable().uniqueIndex()
    val claimedAt = datetime("claimed_at").nullable()
    val createdAt = datetime("created_at")
    val updatedAt = datetime("updated_at")
}
