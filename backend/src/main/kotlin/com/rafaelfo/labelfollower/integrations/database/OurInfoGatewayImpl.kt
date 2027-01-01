package com.rafaelfo.labelfollower.integrations.database

import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.LabelCanonicalization
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.usecases.OurInfoGateway
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.LocalDateTime

@Component
class OurInfoGatewayImpl(
    private val clock: Clock,
) : OurInfoGateway {

    override fun getTracksFrom(label: Label): Set<Track> = transaction {
        val labelEntity = upsertLabel(label)

        val trackIds = LabelTrackTable
            .selectAll()
            .where { LabelTrackTable.label eq labelEntity.id }
            .map { it[LabelTrackTable.track] }

        TrackEntity.find { TrackTable.id inList trackIds }.map { it.toModel() }.toSet()
    }

    override fun saveTracks(tracks: Set<Track>, label: Label) {
        transaction {
            val labelEntity = upsertLabel(label)

            tracks.forEach { track -> linkTrack(labelEntity.id, upsertTrack(track).id) }
        }
    }

    override fun saveLabel(label: Label) {
        transaction { upsertLabel(label) }
    }

    override fun getLabelBy(labelName: String): Label? = transaction {
        val canonicalName = LabelCanonicalization.canonicalKey(labelName)
        LabelEntity.find { LabelTable.canonicalName eq canonicalName }.firstOrNull()?.toModel()
    }

    override fun getLabels(): Set<Label> = transaction {
        LabelEntity.all().map { it.toModel() }.toSet()
    }

    private fun upsertLabel(label: Label): LabelEntity {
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

        return entity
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

    private fun upsertTrack(track: Track): TrackEntity {
        return TrackEntity.find { TrackTable.isrc eq track.isrc }.firstOrNull()
            ?: TrackEntity.new {
                spotifyId = track.spotifyId
                isrc = track.isrc
                name = track.name
                createdAt = LocalDateTime.now(clock)
            }
    }

    private fun linkTrack(labelId: EntityID<Int>, trackId: EntityID<Int>) {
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

    private fun LabelEntity.toModel(): Label {
        val aliases = LabelAliasEntity.find { LabelAliasTable.label eq id }
            .map { it.aliasText }
            .toSet()
        val ownerKeys = LabelOwnerEntity.find { LabelOwnerTable.label eq id }
            .map { it.ownerKey }
            .toSet()
        val artistIds = LabelArtistEntity.find { LabelArtistTable.label eq id }
            .map { it.spotifyArtistId }
            .toSet()
        val copyrights = LabelCopyrightEntity.find { LabelCopyrightTable.label eq id }
            .map { it.copyrightText }
            .toSet()
        return Label(
            canonicalName = canonicalName,
            displayName = displayName,
            aliases = aliases,
            ownerKeys = ownerKeys,
            artistIds = artistIds,
            copyrights = copyrights,
        )
    }
}
