package com.rafaelfo.labelfollower.integrations.database

import org.jetbrains.exposed.v1.core.dao.id.IntIdTable
import org.jetbrains.exposed.v1.javatime.datetime

object SoundeoRunTable : IntIdTable("soundeo_run") {
    val status = varchar("status", 16)
    val openRunKey = integer("open_run_key").nullable().uniqueIndex()
    val claimedAt = datetime("claimed_at").nullable()
    val createdAt = datetime("created_at")
    val updatedAt = datetime("updated_at")
}

object SoundeoRunOutcomeTable : IntIdTable("soundeo_run_outcome") {
    val run = reference("run_id", SoundeoRunTable)
    val spotifyTrackId = varchar("spotify_track_id", 64)
    val name = varchar("name", 255)
    val artists = text("artists")
    val outcome = varchar("outcome", 32)
    val soundeoUrl = varchar("soundeo_url", 1024).nullable()
    val reason = varchar("reason", 64).nullable()
    val addedToDestination = bool("added_to_destination")
    val removedFromSource = bool("removed_from_source")
    val createdAt = datetime("created_at")
    val updatedAt = datetime("updated_at")

    init { uniqueIndex(run, spotifyTrackId) }
}
