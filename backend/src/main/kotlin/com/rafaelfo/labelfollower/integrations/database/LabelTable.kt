package com.rafaelfo.labelfollower.integrations.database

import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.dao.id.IntIdTable
import org.jetbrains.exposed.v1.dao.IntEntity
import org.jetbrains.exposed.v1.dao.IntEntityClass
import org.jetbrains.exposed.v1.javatime.datetime

object LabelTable : IntIdTable("label") {
    val canonicalName = varchar("canonical_name", 255).uniqueIndex()
    val displayName = varchar("display_name", 255)
    val spotifyPlaylistId = varchar("spotify_playlist_id", 64).nullable()
    val createdAt = datetime("created_at")
}

class LabelEntity(id: EntityID<Int>) : IntEntity(id) {
    companion object : IntEntityClass<LabelEntity>(LabelTable)

    var canonicalName by LabelTable.canonicalName
    var displayName by LabelTable.displayName
    var spotifyPlaylistId by LabelTable.spotifyPlaylistId
    var createdAt by LabelTable.createdAt
}

object LabelAliasTable : IntIdTable("label_alias") {
    val label = reference("label_id", LabelTable)
    val aliasText = varchar("alias_text", 255)
    val aliasKey = varchar("alias_key", 255).uniqueIndex()
    val createdAt = datetime("created_at")
}

class LabelAliasEntity(id: EntityID<Int>) : IntEntity(id) {
    companion object : IntEntityClass<LabelAliasEntity>(LabelAliasTable)

    var label by LabelEntity referencedOn LabelAliasTable.label
    var aliasText by LabelAliasTable.aliasText
    var aliasKey by LabelAliasTable.aliasKey
    var createdAt by LabelAliasTable.createdAt
}

object LabelOwnerTable : IntIdTable("label_owner") {
    val label = reference("label_id", LabelTable)
    val ownerKey = varchar("owner_key", 255)
    val createdAt = datetime("created_at")

    // A label's normalized P-type owner set is additive; the same key must not be recorded twice.
    init { uniqueIndex(label, ownerKey) }
}

class LabelOwnerEntity(id: EntityID<Int>) : IntEntity(id) {
    companion object : IntEntityClass<LabelOwnerEntity>(LabelOwnerTable)

    var label by LabelEntity referencedOn LabelOwnerTable.label
    var ownerKey by LabelOwnerTable.ownerKey
    var createdAt by LabelOwnerTable.createdAt
}

object LabelArtistTable : IntIdTable("label_artist") {
    val label = reference("label_id", LabelTable)
    val spotifyArtistId = varchar("spotify_artist_id", 64)
    val createdAt = datetime("created_at")

    // The accepted artist roster is additive; the same artist must not be recorded twice.
    init { uniqueIndex(label, spotifyArtistId) }
}

class LabelArtistEntity(id: EntityID<Int>) : IntEntity(id) {
    companion object : IntEntityClass<LabelArtistEntity>(LabelArtistTable)

    var label by LabelEntity referencedOn LabelArtistTable.label
    var spotifyArtistId by LabelArtistTable.spotifyArtistId
    var createdAt by LabelArtistTable.createdAt
}

object LabelCopyrightTable : IntIdTable("label_copyright") {
    val label = reference("label_id", LabelTable)
    val copyrightText = varchar("copyright_text", 255)
    val createdAt = datetime("created_at")

    // A label accumulates copyright strings over time; the same text must not be recorded twice.
    init { uniqueIndex(label, copyrightText) }
}

class LabelCopyrightEntity(id: EntityID<Int>) : IntEntity(id) {
    companion object : IntEntityClass<LabelCopyrightEntity>(LabelCopyrightTable)

    var label by LabelEntity referencedOn LabelCopyrightTable.label
    var copyrightText by LabelCopyrightTable.copyrightText
    var createdAt by LabelCopyrightTable.createdAt
}

object LabelCandidateTable : IntIdTable("label_candidate") {
    val label = reference("label_id", LabelTable)
    val spotifyAlbumId = varchar("spotify_album_id", 64)
    val spotifyTrackId = varchar("spotify_track_id", 64).nullable()
    val albumName = varchar("album_name", 255)
    val trackName = varchar("track_name", 255).nullable()
    val artists = varchar("artists", 512)
    val releaseDate = varchar("release_date", 10)
    val reportedLabel = varchar("reported_label", 255)
    val triggerSource = varchar("trigger_source", 16)
    val status = varchar("status", 16)
    val createdAt = datetime("created_at")
    val updatedAt = datetime("updated_at")

    init { uniqueIndex(label, spotifyAlbumId) }
}

class LabelCandidateEntity(id: EntityID<Int>) : IntEntity(id) {
    companion object : IntEntityClass<LabelCandidateEntity>(LabelCandidateTable)

    var label by LabelEntity referencedOn LabelCandidateTable.label
    var spotifyAlbumId by LabelCandidateTable.spotifyAlbumId
    var spotifyTrackId by LabelCandidateTable.spotifyTrackId
    var albumName by LabelCandidateTable.albumName
    var trackName by LabelCandidateTable.trackName
    var artists by LabelCandidateTable.artists
    var releaseDate by LabelCandidateTable.releaseDate
    var reportedLabel by LabelCandidateTable.reportedLabel
    var triggerSource by LabelCandidateTable.triggerSource
    var status by LabelCandidateTable.status
    var createdAt by LabelCandidateTable.createdAt
    var updatedAt by LabelCandidateTable.updatedAt
}

object LabelCandidateOwnerTable : IntIdTable("label_candidate_owner") {
    val candidate = reference("candidate_id", LabelCandidateTable)
    val ownerKey = varchar("owner_key", 255)
    val createdAt = datetime("created_at")

    init { uniqueIndex(candidate, ownerKey) }
}

class LabelCandidateOwnerEntity(id: EntityID<Int>) : IntEntity(id) {
    companion object : IntEntityClass<LabelCandidateOwnerEntity>(LabelCandidateOwnerTable)

    var candidate by LabelCandidateEntity referencedOn LabelCandidateOwnerTable.candidate
    var ownerKey by LabelCandidateOwnerTable.ownerKey
    var createdAt by LabelCandidateOwnerTable.createdAt
}
