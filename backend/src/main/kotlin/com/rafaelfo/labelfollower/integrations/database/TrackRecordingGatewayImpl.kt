package com.rafaelfo.labelfollower.integrations.database

import com.rafaelfo.labelfollower.models.Album
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.LabelCanonicalization
import com.rafaelfo.labelfollower.models.ReleaseDatePrecision
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.usecases.TrackRecordingGateway
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.insertAndGetId
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.LocalDateTime

@Component
class TrackRecordingGatewayImpl(
    private val clock: Clock,
) : TrackRecordingGateway {

    override fun recordLabel(label: Label) {
        transaction {
            val entity = LabelEntity.find { LabelTable.canonicalName eq label.canonicalName }.firstOrNull()
                ?: LabelEntity.new {
                    canonicalName = label.canonicalName
                    displayName = label.displayName
                    createdAt = LocalDateTime.now(clock)
                }

            addAliases(entity, label.aliases)
            addOwners(entity, label.ownerKeys)
            addArtists(entity, label.artistIds)
            addCopyrights(entity, label.copyrights)
        }
    }

    override fun recordAlbum(canonicalKey: String, album: Album) {
        transaction {
            val canonicalName = LabelCanonicalization.canonicalKey(canonicalKey)
            val labelId = LabelTable.selectAll()
                .where { LabelTable.canonicalName eq canonicalName }
                .map { it[LabelTable.id] }
                .firstOrNull()
                ?: error("Label $canonicalKey is not persisted")
            val albumId = upsertAlbum(album)
            for (track in album.tracks) {
                val trackId = upsertTrack(track).id
                linkAlbumTrack(albumId, trackId)
                linkLabelTrack(labelId, trackId)
            }
        }
    }

    private fun addAliases(entity: LabelEntity, aliases: Set<String>) {
        for (aliasText in aliases) {
            val aliasKey = LabelCanonicalization.canonicalKey(aliasText)
            val alreadyTaken = LabelAliasEntity.find { LabelAliasTable.aliasKey eq aliasKey }.any()
            if (!alreadyTaken) {
                LabelAliasEntity.new {
                    label = entity
                    this.aliasText = aliasText
                    this.aliasKey = aliasKey
                    createdAt = LocalDateTime.now(clock)
                }
            }
        }
    }

    private fun addOwners(entity: LabelEntity, ownerKeys: Set<String>) {
        val existing = LabelOwnerEntity.find { LabelOwnerTable.label eq entity.id }
            .map { it.ownerKey }
            .toSet()

        for (newOwnerKey in ownerKeys - existing) {
            LabelOwnerEntity.new {
                label = entity
                ownerKey = newOwnerKey
                createdAt = LocalDateTime.now(clock)
            }
        }
    }

    private fun addArtists(entity: LabelEntity, artistIds: Set<String>) {
        val existing = LabelArtistEntity.find { LabelArtistTable.label eq entity.id }
            .map { it.spotifyArtistId }
            .toSet()

        for (newArtistId in artistIds - existing) {
            LabelArtistEntity.new {
                label = entity
                spotifyArtistId = newArtistId
                createdAt = LocalDateTime.now(clock)
            }
        }
    }

    private fun addCopyrights(entity: LabelEntity, copyrights: Set<String>) {
        val existing = LabelCopyrightEntity.find { LabelCopyrightTable.label eq entity.id }
            .map { it.copyrightText }
            .toSet()

        for (newCopyright in copyrights - existing) {
            LabelCopyrightEntity.new {
                label = entity
                copyrightText = newCopyright
                createdAt = LocalDateTime.now(clock)
            }
        }
    }

    private fun upsertTrack(track: Track): TrackEntity =
        TrackEntity.find { TrackTable.isrc eq track.isrc }.firstOrNull()?.apply {
            spotifyId = track.spotifyId
            name = track.name
        } ?: TrackEntity.new {
            spotifyId = track.spotifyId
            isrc = track.isrc
            name = track.name
            createdAt = LocalDateTime.now(clock)
        }

    private fun upsertAlbum(album: Album): EntityID<Int> {
        val existing = AlbumTable.selectAll()
            .where { AlbumTable.spotifyId eq album.albumId }
            .map { it[AlbumTable.id] }
            .firstOrNull()
        return if (existing == null) {
            AlbumTable.insertAndGetId {
                it[spotifyId] = album.albumId
                it[name] = album.name
                it[releaseDate] = album.releaseDate.raw
                it[releaseDatePrecision] = album.releaseDate.precision.storageValue()
                it[albumType] = album.albumType
                it[createdAt] = LocalDateTime.now(clock)
            }
        } else {
            AlbumTable.update({ AlbumTable.id eq existing }) {
                it[name] = album.name
                it[releaseDate] = album.releaseDate.raw
                it[releaseDatePrecision] = album.releaseDate.precision.storageValue()
                it[albumType] = album.albumType
            }
            existing
        }
    }

    private fun linkAlbumTrack(albumId: EntityID<Int>, trackId: EntityID<Int>) {
        val alreadyLinked = AlbumTrackTable
            .selectAll()
            .where { (AlbumTrackTable.album eq albumId) and (AlbumTrackTable.track eq trackId) }
            .any()

        if (!alreadyLinked) {
            AlbumTrackTable.insert {
                it[album] = albumId
                it[track] = trackId
                it[createdAt] = LocalDateTime.now(clock)
            }
        }
    }

    private fun linkLabelTrack(labelId: EntityID<Int>, trackId: EntityID<Int>) {
        val alreadyLinked = LabelTrackTable
            .selectAll()
            .where { (LabelTrackTable.label eq labelId) and (LabelTrackTable.track eq trackId) }
            .any()

        if (!alreadyLinked) {
            LabelTrackTable.insert {
                it[label] = labelId
                it[track] = trackId
                it[createdAt] = LocalDateTime.now(clock)
            }
        }
    }
}

private fun ReleaseDatePrecision.storageValue(): String = when (this) {
    ReleaseDatePrecision.DAY -> "day"
    ReleaseDatePrecision.MONTH -> "month"
    ReleaseDatePrecision.YEAR -> "year"
}
