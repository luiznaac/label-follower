package com.rafaelfo.labelfollower.integrations.database

import com.rafaelfo.labelfollower.models.CandidateEvidence
import com.rafaelfo.labelfollower.models.CandidateStatus
import com.rafaelfo.labelfollower.models.CandidateTriggerSource
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.LabelCandidate
import com.rafaelfo.labelfollower.models.LabelCanonicalization
import com.rafaelfo.labelfollower.usecases.OurInfoGateway
import com.rafaelfo.labelfollower.usecases.error.ConflictException
import com.rafaelfo.labelfollower.usecases.error.InvalidArgumentException
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.LocalDateTime

@Component
class OurInfoGatewayImpl(
    private val clock: Clock,
) : OurInfoGateway {

    override fun knownTrackIsrcs(canonicalKey: String): Set<String> = transaction {
        val labelId = labelIdFor(canonicalKey) ?: return@transaction emptySet()

        val trackIds = LabelTrackTable.selectAll()
            .where { LabelTrackTable.label eq labelId }
            .map { it[LabelTrackTable.track] }
        if (trackIds.isEmpty()) {
            emptySet()
        } else {
            TrackTable.selectAll()
                .where { TrackTable.id inList trackIds }
                .map { it[TrackTable.isrc] }
                .toSet()
        }
    }

    override fun recordedTrackCount(canonicalKey: String): Int = transaction {
        val labelId = labelIdFor(canonicalKey) ?: return@transaction 0

        LabelTrackTable.selectAll()
            .where { LabelTrackTable.label eq labelId }
            .count()
            .toInt()
    }

    private fun labelIdFor(canonicalKey: String): EntityID<Int>? = LabelTable.selectAll()
        .where { LabelTable.canonicalName eq canonicalKey }
        .map { it[LabelTable.id] }
        .firstOrNull()

    override fun getLabelBy(labelName: String): Label? = transaction {
        val canonicalName = LabelCanonicalization.canonicalKey(labelName)
        val entity = LabelEntity.find { LabelTable.canonicalName eq canonicalName }.firstOrNull()
            ?: return@transaction null
        toModels(listOf(entity)).single()
    }

    override fun getLabels(): Set<Label> = transaction {
        toModels(LabelEntity.all().toList())
    }

    override fun setLabelPlaylistId(canonicalKey: String, playlistId: String) {
        writeLabelPlaylistId(canonicalKey = canonicalKey, playlistId = playlistId)
    }

    override fun clearLabelPlaylistId(canonicalKey: String) {
        writeLabelPlaylistId(canonicalKey = canonicalKey, playlistId = null)
    }

    private fun writeLabelPlaylistId(canonicalKey: String, playlistId: String?) {
        transaction {
            LabelTable.update({ LabelTable.canonicalName eq canonicalKey }) {
                it[LabelTable.spotifyPlaylistId] = playlistId
            }
        }
    }

    override fun recordCandidate(label: Label, evidence: CandidateEvidence): LabelCandidate = transaction {
        val labelEntity = findOrCreateLabel(label, clock)
        val existing = LabelCandidateEntity.find {
            (LabelCandidateTable.label eq labelEntity.id) and
                (LabelCandidateTable.spotifyAlbumId eq evidence.spotifyAlbumId)
        }.firstOrNull()
        if (existing != null) {
            existing.toModel(labelEntity)
        } else {
            insertCandidate(labelEntity, evidence)
        }
    }

    override fun getCandidates(status: CandidateStatus?): List<LabelCandidate> = transaction {
        LabelCandidateEntity.all()
            .filter { status == null || it.status == status.toStorage() }
            .map { it.toModel(it.label) }
            .sortedBy { it.id }
    }

    override fun getCandidate(candidateId: Int): LabelCandidate? = transaction {
        findCandidateEntity(candidateId)?.let { it.toModel(it.label) }
    }

    override fun confirmCandidate(
        candidateId: Int,
        addAlias: Boolean,
        addOwners: Boolean,
    ): LabelCandidate = transaction {
        val entity = findCandidateEntity(candidateId) ?: throw ResourceNotFoundException()
        if (entity.status != CandidateStatus.PENDING.toStorage()) {
            throw ConflictException()
        }
        val candidate = entity.toModel(entity.label)
        if (addAlias) {
            addAliases(entity.label, setOf(candidate.evidence.reportedLabel), clock)
        }
        if (addOwners) {
            val normalizedOwners = candidate.evidence.ownerKeys
                .map(LabelCanonicalization::ownerKey)
                .filter { it.isNotBlank() }
                .toSet()
            addOwners(entity.label, normalizedOwners, clock)
        }
        entity.status = CandidateStatus.ACCEPTED.toStorage()
        entity.updatedAt = LocalDateTime.now(clock)
        entity.toModel(entity.label)
    }

    override fun decideCandidate(candidateId: Int, status: CandidateStatus): LabelCandidate = transaction {
        if (status == CandidateStatus.PENDING) {
            throw InvalidArgumentException()
        }
        val entity = findCandidateEntity(candidateId) ?: throw ResourceNotFoundException()
        if (entity.status != CandidateStatus.PENDING.toStorage()) {
            throw ConflictException()
        }
        entity.status = status.toStorage()
        entity.updatedAt = LocalDateTime.now(clock)
        entity.toModel(entity.label)
    }

    private fun insertCandidate(labelEntity: LabelEntity, evidence: CandidateEvidence): LabelCandidate =
        try {
            val now = LocalDateTime.now(clock)
            val entity = LabelCandidateEntity.new {
                label = labelEntity
                spotifyAlbumId = evidence.spotifyAlbumId
                spotifyTrackId = evidence.spotifyTrackId
                albumName = evidence.albumName
                trackName = evidence.trackName
                artists = evidence.artists
                releaseDate = evidence.releaseDate
                reportedLabel = evidence.reportedLabel
                triggerSource = evidence.triggerSource.toStorage()
                status = CandidateStatus.PENDING.toStorage()
                createdAt = now
                updatedAt = now
            }
            for (ownerKey in evidence.ownerKeys) {
                LabelCandidateOwnerEntity.new {
                    candidate = entity
                    this.ownerKey = ownerKey
                    this.createdAt = now
                }
            }
            entity.toModel(labelEntity)
        } catch (exception: ExposedSQLException) {
            LabelCandidateEntity.find {
                (LabelCandidateTable.label eq labelEntity.id) and
                    (LabelCandidateTable.spotifyAlbumId eq evidence.spotifyAlbumId)
            }.firstOrNull()?.toModel(labelEntity) ?: throw exception
        }

    private fun findCandidateEntity(candidateId: Int): LabelCandidateEntity? =
        LabelCandidateEntity.find {
            LabelCandidateTable.id eq EntityID(candidateId, LabelCandidateTable)
        }.firstOrNull()

    private fun toModels(entities: List<LabelEntity>): Set<Label> {
        if (entities.isEmpty()) {
            return emptySet()
        }
        val labelIds = entities.map { it.id }
        val aliasesByLabel = LabelAliasTable.selectAll()
            .where { LabelAliasTable.label inList labelIds }
            .groupBy({ it[LabelAliasTable.label].value }, { it[LabelAliasTable.aliasText] })
        val ownersByLabel = LabelOwnerTable.selectAll()
            .where { LabelOwnerTable.label inList labelIds }
            .groupBy({ it[LabelOwnerTable.label].value }, { it[LabelOwnerTable.ownerKey] })
        val artistsByLabel = LabelArtistTable.selectAll()
            .where { LabelArtistTable.label inList labelIds }
            .groupBy({ it[LabelArtistTable.label].value }, { it[LabelArtistTable.spotifyArtistId] })
        val copyrightsByLabel = LabelCopyrightTable.selectAll()
            .where { LabelCopyrightTable.label inList labelIds }
            .groupBy({ it[LabelCopyrightTable.label].value }, { it[LabelCopyrightTable.copyrightText] })

        return entities.map { entity ->
            Label(
                canonicalName = entity.canonicalName,
                displayName = entity.displayName,
                aliases = aliasesByLabel[entity.id.value].orEmpty().toSet(),
                ownerKeys = ownersByLabel[entity.id.value].orEmpty().toSet(),
                artistIds = artistsByLabel[entity.id.value].orEmpty().toSet(),
                copyrights = copyrightsByLabel[entity.id.value].orEmpty().toSet(),
                playlistId = entity.spotifyPlaylistId,
            )
        }.toSet()
    }

    private fun LabelCandidateEntity.toModel(labelEntity: LabelEntity): LabelCandidate = LabelCandidate(
        id = id.value,
        labelCanonicalName = labelEntity.canonicalName,
        labelDisplayName = labelEntity.displayName,
        evidence = CandidateEvidence(
            spotifyAlbumId = spotifyAlbumId,
            spotifyTrackId = spotifyTrackId,
            albumName = albumName,
            artists = artists,
            releaseDate = releaseDate,
            trackName = trackName,
            reportedLabel = reportedLabel,
            ownerKeys = LabelCandidateOwnerEntity.find { LabelCandidateOwnerTable.candidate eq id }
                .map { it.ownerKey }
                .toSet(),
            triggerSource = triggerSource.toTriggerSource(),
        ),
        status = status.toCandidateStatus(),
    )
}

private fun CandidateTriggerSource.toStorage(): String = when (this) {
    CandidateTriggerSource.OWNER -> "owner"
    CandidateTriggerSource.ARTIST -> "artist"
    CandidateTriggerSource.SEARCH -> "search"
}

private fun String.toTriggerSource(): CandidateTriggerSource = when (this) {
    "owner" -> CandidateTriggerSource.OWNER
    "artist" -> CandidateTriggerSource.ARTIST
    "search" -> CandidateTriggerSource.SEARCH
    else -> error("Unknown candidate trigger source: $this")
}

private fun CandidateStatus.toStorage(): String = when (this) {
    CandidateStatus.PENDING -> "pending"
    CandidateStatus.ACCEPTED -> "accepted"
    CandidateStatus.REJECTED -> "rejected"
}

private fun String.toCandidateStatus(): CandidateStatus = when (this) {
    "pending" -> CandidateStatus.PENDING
    "accepted" -> CandidateStatus.ACCEPTED
    "rejected" -> CandidateStatus.REJECTED
    else -> error("Unknown candidate status: $this")
}
