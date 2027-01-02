package com.rafaelfo.labelfollower.integrations.database

import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.PlaylistRun
import com.rafaelfo.labelfollower.models.PlaylistRunStatus
import com.rafaelfo.labelfollower.models.PlaylistRunTrack
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.usecases.PlaylistRunGateway
import com.rafaelfo.labelfollower.usecases.error.ConflictException
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import org.jetbrains.exposed.v1.jdbc.Query
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.insertAndGetId
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.LocalDateTime

internal val STALE_CLAIM_WINDOW: Duration = Duration.ofMinutes(10)

@Component
class PlaylistRunGatewayImpl(
    private val clock: Clock,
) : PlaylistRunGateway {

    override fun findOpenRun(label: Label): PlaylistRun? = transaction {
        val labelId = findLabelId(label) ?: return@transaction null
        openRunQuery(labelId)
            .map { it.toRunModel() }
            .firstOrNull()
    }

    override fun isClaimLive(run: PlaylistRun): Boolean =
        run.claimedAt?.isAfter(LocalDateTime.now(clock).minus(STALE_CLAIM_WINDOW)) ?: false

    override fun claim(runId: Int): Boolean = transaction {
        val now = LocalDateTime.now(clock)
        val staleBefore = now.minus(STALE_CLAIM_WINDOW)
        PlaylistRunTable.update({
            (PlaylistRunTable.id eq EntityID(runId, PlaylistRunTable)) and
                (PlaylistRunTable.status eq OPEN_STATUS) and
                (PlaylistRunTable.claimedAt.isNull() or (PlaylistRunTable.claimedAt lessEq staleBefore))
        }) {
            it[PlaylistRunTable.claimedAt] = now
            it[PlaylistRunTable.updatedAt] = now
        } == 1
    }

    override fun releaseClaim(runId: Int) {
        transaction {
            PlaylistRunTable.update({
                PlaylistRunTable.id eq EntityID(runId, PlaylistRunTable)
            }) {
                it[PlaylistRunTable.claimedAt] = null
                it[PlaylistRunTable.updatedAt] = LocalDateTime.now(clock)
            }
        }
    }

    override fun createRun(label: Label, spotifyPlaylistId: String): PlaylistRun = transaction {
        val labelId = findLabelId(label) ?: error("Label ${label.displayName} is not persisted")
        if (openRunQuery(labelId).any()) {
            throw ConflictException()
        }

        val now = LocalDateTime.now(clock)
        val runId = try {
            PlaylistRunTable.insertAndGetId {
                it[PlaylistRunTable.label] = labelId
                it[PlaylistRunTable.spotifyPlaylistId] = spotifyPlaylistId
                it[PlaylistRunTable.status] = OPEN_STATUS
                it[PlaylistRunTable.openLabelId] = labelId.value
                it[PlaylistRunTable.claimedAt] = now
                it[PlaylistRunTable.createdAt] = now
                it[PlaylistRunTable.updatedAt] = now
            }
        } catch (exception: ExposedSQLException) {
            if (openRunQuery(labelId).any()) {
                throw ConflictException(exception)
            }
            throw exception
        }

        PlaylistRun(
            id = runId.value,
            playlistId = spotifyPlaylistId,
            status = PlaylistRunStatus.OPEN,
            claimedAt = now,
        )
    }

    override fun appendTracks(runId: Int, tracks: Set<Track>) {
        transaction {
            requireOpenRun(runId)
            val runEntityId = EntityID(runId, PlaylistRunTable)
            val existingIsrcs = PlaylistRunTrackTable.selectAll()
                .where { PlaylistRunTrackTable.run eq runEntityId }
                .map { it[PlaylistRunTrackTable.isrc] }
                .toSet()
            val now = LocalDateTime.now(clock)

            tracks.filterNot { it.isrc in existingIsrcs }.forEach { track ->
                PlaylistRunTrackTable.insert {
                    it[PlaylistRunTrackTable.run] = runEntityId
                    it[PlaylistRunTrackTable.isrc] = track.isrc
                    it[PlaylistRunTrackTable.spotifyTrackId] = track.spotifyId
                    it[PlaylistRunTrackTable.name] = track.name
                    it[PlaylistRunTrackTable.added] = false
                    it[PlaylistRunTrackTable.createdAt] = now
                    it[PlaylistRunTrackTable.updatedAt] = now
                }
            }
        }
    }

    override fun recordTrackProgress(runId: Int, isrc: String, added: Boolean) {
        transaction {
            val updated = PlaylistRunTrackTable.update({
                (PlaylistRunTrackTable.run eq EntityID(runId, PlaylistRunTable)) and
                    (PlaylistRunTrackTable.isrc eq isrc)
            }) {
                it[PlaylistRunTrackTable.added] = added
                it[PlaylistRunTrackTable.updatedAt] = LocalDateTime.now(clock)
            }
            check(updated == 1) { "No playlist run track for run $runId and ISRC $isrc" }
        }
    }

    override fun markRunComplete(runId: Int) = finishRun(runId, COMPLETE_STATUS)

    override fun markRunFailed(runId: Int) = finishRun(runId, FAILED_STATUS)

    override fun getRunTracks(runId: Int): List<PlaylistRunTrack> = transaction {
        PlaylistRunTrackTable.selectAll()
            .where { PlaylistRunTrackTable.run eq EntityID(runId, PlaylistRunTable) }
            .orderBy(PlaylistRunTrackTable.id to SortOrder.ASC)
            .map { it.toTrackModel() }
    }

    override fun deliveredIsrcs(label: Label): Set<String> = transaction {
        val labelId = findLabelId(label) ?: return@transaction emptySet()
        val runIds = PlaylistRunTable.selectAll()
            .where { PlaylistRunTable.label eq labelId }
            .map { it[PlaylistRunTable.id] }
        if (runIds.isEmpty()) {
            emptySet()
        } else {
            PlaylistRunTrackTable.selectAll()
                .where { (PlaylistRunTrackTable.run inList runIds) and (PlaylistRunTrackTable.added eq true) }
                .map { it[PlaylistRunTrackTable.isrc] }
                .toSet()
        }
    }

    private fun findLabelId(label: Label): EntityID<Int>? = LabelTable.selectAll()
        .where { LabelTable.canonicalName eq label.canonicalName }
        .map { it[LabelTable.id] }
        .firstOrNull()

    private fun openRunQuery(labelId: EntityID<Int>): Query = PlaylistRunTable.selectAll()
        .where { (PlaylistRunTable.label eq labelId) and (PlaylistRunTable.status eq OPEN_STATUS) }

    private fun requireOpenRun(runId: Int) {
        val status = PlaylistRunTable.selectAll()
            .where { PlaylistRunTable.id eq EntityID(runId, PlaylistRunTable) }
            .map { it[PlaylistRunTable.status] }
            .firstOrNull()
        check(status == OPEN_STATUS) { "Playlist run $runId is not open" }
    }

    private fun finishRun(runId: Int, status: String) {
        transaction {
            val updated = PlaylistRunTable.update({
                (PlaylistRunTable.id eq EntityID(runId, PlaylistRunTable)) and
                    (PlaylistRunTable.status eq OPEN_STATUS)
            }) {
                it[PlaylistRunTable.status] = status
                it[PlaylistRunTable.openLabelId] = null
                it[PlaylistRunTable.claimedAt] = null
                it[PlaylistRunTable.updatedAt] = LocalDateTime.now(clock)
            }
            check(updated == 1) { "Playlist run $runId is not open" }
        }
    }

    private fun ResultRow.toRunModel() = PlaylistRun(
        id = this[PlaylistRunTable.id].value,
        playlistId = this[PlaylistRunTable.spotifyPlaylistId],
        status = this[PlaylistRunTable.status].toRunStatus(),
        claimedAt = this[PlaylistRunTable.claimedAt],
    )

    private fun ResultRow.toTrackModel() = PlaylistRunTrack(
        track = Track(
            name = this[PlaylistRunTrackTable.name],
            isrc = this[PlaylistRunTrackTable.isrc],
            spotifyId = this[PlaylistRunTrackTable.spotifyTrackId],
        ),
        added = this[PlaylistRunTrackTable.added],
    )

    private fun String.toRunStatus(): PlaylistRunStatus = when (this) {
        OPEN_STATUS -> PlaylistRunStatus.OPEN
        COMPLETE_STATUS -> PlaylistRunStatus.COMPLETE
        FAILED_STATUS -> PlaylistRunStatus.FAILED
        else -> error("Unknown playlist run status: $this")
    }

    companion object {
        private const val OPEN_STATUS = "open"
        private const val COMPLETE_STATUS = "complete"
        private const val FAILED_STATUS = "failed"
    }
}
