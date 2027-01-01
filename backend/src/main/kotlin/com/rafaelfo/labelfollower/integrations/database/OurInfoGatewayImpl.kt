package com.rafaelfo.labelfollower.integrations.database

import com.rafaelfo.labelfollower.models.CandidateEvidence
import com.rafaelfo.labelfollower.models.CandidateStatus
import com.rafaelfo.labelfollower.models.CandidateTriggerSource
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.LabelCandidate
import com.rafaelfo.labelfollower.models.LabelCanonicalization
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.usecases.OurInfoGateway
import com.rafaelfo.labelfollower.usecases.error.ConflictException
import com.rafaelfo.labelfollower.usecases.error.InvalidArgumentException
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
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

    override fun recordCandidate(label: Label, evidence: CandidateEvidence): LabelCandidate = transaction {
        val labelEntity = upsertLabel(label)
        val existing = findCandidateEntity(labelEntity.id, evidence.spotifyAlbumId)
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
                    createdAt = now
                }
            }
            entity.toModel(labelEntity)
        } catch (exception: ExposedSQLException) {
            findCandidateEntity(labelEntity.id, evidence.spotifyAlbumId)?.toModel(labelEntity) ?: throw exception
        }

    private fun findCandidateEntity(labelId: EntityID<Int>, spotifyAlbumId: String): LabelCandidateEntity? =
        LabelCandidateEntity.find {
            (LabelCandidateTable.label eq labelId) and
                (LabelCandidateTable.spotifyAlbumId eq spotifyAlbumId)
        }.firstOrNull()

    private fun findCandidateEntity(candidateId: Int): LabelCandidateEntity? =
        LabelCandidateEntity.find {
            LabelCandidateTable.id eq EntityID(candidateId, LabelCandidateTable)
        }.firstOrNull()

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
