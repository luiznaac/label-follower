package com.rafaelfo.labelfollower.integrations.database

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.dao.id.IntIdTable
import org.jetbrains.exposed.v1.javatime.datetime

object AlbumTable : IntIdTable("album") {
    val spotifyId = varchar("spotify_id", 64).uniqueIndex()
    val name = varchar("name", 255)
    val releaseDate = varchar("release_date", 10)
    val releaseDatePrecision = varchar("release_date_precision", 10)
    val albumType = varchar("album_type", 32)
    val createdAt = datetime("created_at")
}

object AlbumTrackTable : Table("album_track") {
    val album = reference("album_id", AlbumTable)
    val track = reference("track_id", TrackTable)
    val createdAt = datetime("created_at")

    override val primaryKey = PrimaryKey(album, track)
}
