package com.rafaelfo.labelfollower.integrations.database

import com.rafaelfo.labelfollower.integrations.httputils.sharedJsonMapper
import com.rafaelfo.labelfollower.models.SoundeoConfig
import com.rafaelfo.labelfollower.models.SoundeoOutcome
import com.rafaelfo.labelfollower.models.SoundeoRun
import com.rafaelfo.labelfollower.models.SoundeoRunSnapshot
import com.rafaelfo.labelfollower.models.SoundeoRunStatus
import com.rafaelfo.labelfollower.models.SoundeoTrackOutcome
import com.rafaelfo.labelfollower.usecases.SoundeoCheckStore
import com.rafaelfo.labelfollower.usecases.error.ConflictException
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.insertAndGetId
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.LocalDateTime

// A synchronous Soundeo check may run for up to the one-hour proxy timeout, so a live claim must
// outlast that window or a concurrent request could reclaim a healthy long run.
internal val SOUNDEO_STALE_CLAIM_WINDOW: Duration = Duration.ofHours(2)

@Component
class SoundeoCheckStoreImpl(
    private val clock: Clock,
) : SoundeoCheckStore {

    override fun findConfig(): SoundeoConfig? = transaction {
        SoundeoConfigTable.selectAll()
            .map { it.toConfig() }
            .firstOrNull()
    }

    override fun saveConfig(config: SoundeoConfig): SoundeoConfig = transaction {
        val now = LocalDateTime.now(clock)
        val existingId = SoundeoConfigTable.selectAll()
            .map { it[SoundeoConfigTable.id] }
            .firstOrNull()
        if (existingId == null) {
            SoundeoConfigTable.insert {
                it[sourcePlaylistId] = config.sourcePlaylistId
                it[inSoundeoPlaylistId] = config.inSoundeoPlaylistId
                it[notInSoundeoPlaylistId] = config.notInSoundeoPlaylistId
                it[createdAt] = now
                it[updatedAt] = now
            }
        } else {
            SoundeoConfigTable.update({ SoundeoConfigTable.id eq existingId }) {
                it[sourcePlaylistId] = config.sourcePlaylistId
                it[inSoundeoPlaylistId] = config.inSoundeoPlaylistId
                it[notInSoundeoPlaylistId] = config.notInSoundeoPlaylistId
                it[updatedAt] = now
            }
        }
        config
    }

    override fun findOpenRun(): SoundeoRun? = transaction {
        findOpenRunInTransaction()
    }

    override fun isClaimLive(run: SoundeoRun): Boolean =
        run.claimedAt?.isAfter(LocalDateTime.now(clock).minus(SOUNDEO_STALE_CLAIM_WINDOW)) ?: false

    override fun claim(runId: Int): Boolean = transaction {
        val now = LocalDateTime.now(clock)
        val staleBefore = now.minus(SOUNDEO_STALE_CLAIM_WINDOW)
        SoundeoRunTable.update({
            (SoundeoRunTable.id eq EntityID(runId, SoundeoRunTable)) and
                (SoundeoRunTable.status eq OPEN_STATUS) and
                (SoundeoRunTable.claimedAt.isNull() or (SoundeoRunTable.claimedAt lessEq staleBefore))
        }) {
            it[SoundeoRunTable.claimedAt] = now
            it[SoundeoRunTable.updatedAt] = now
        } == 1
    }

    override fun releaseClaim(runId: Int) {
        transaction {
            SoundeoRunTable.update({
                SoundeoRunTable.id eq EntityID(runId, SoundeoRunTable)
            }) {
                it[SoundeoRunTable.claimedAt] = null
                it[SoundeoRunTable.updatedAt] = LocalDateTime.now(clock)
            }
        }
    }

    override fun createRun(): SoundeoRun = transaction {
        if (findOpenRunInTransaction() != null) {
            throw ConflictException()
        }
        val now = LocalDateTime.now(clock)
        val runId = try {
            SoundeoRunTable.insertAndGetId {
                it[status] = OPEN_STATUS
                it[openRunKey] = OPEN_RUN_KEY
                it[claimedAt] = now
                it[createdAt] = now
                it[updatedAt] = now
            }
        } catch (exception: ExposedSQLException) {
            if (findOpenRunInTransaction() != null) {
                throw ConflictException(exception)
            }
            throw exception
        }
        SoundeoRun(
            id = runId.value,
            status = SoundeoRunStatus.OPEN,
            claimedAt = now,
        )
    }

    override fun recordOutcome(runId: Int, outcome: SoundeoTrackOutcome) {
        transaction {
            val runEntityId = EntityID(runId, SoundeoRunTable)
            val now = LocalDateTime.now(clock)
            val existingId = SoundeoRunOutcomeTable.selectAll()
                .where {
                    (SoundeoRunOutcomeTable.run eq runEntityId) and
                        (SoundeoRunOutcomeTable.spotifyTrackId eq outcome.spotifyId)
                }
                .map { it[SoundeoRunOutcomeTable.id] }
                .firstOrNull()
            if (existingId == null) {
                SoundeoRunOutcomeTable.insert {
                    applyOutcome(it, runEntityId, outcome)
                    it[createdAt] = now
                    it[updatedAt] = now
                }
            } else {
                SoundeoRunOutcomeTable.update({ SoundeoRunOutcomeTable.id eq existingId }) {
                    applyOutcome(it, runEntityId, outcome)
                    it[updatedAt] = now
                }
            }
        }
    }

    override fun markRunComplete(runId: Int) = finishRun(runId, COMPLETE_STATUS)

    override fun markRunFailed(runId: Int) = finishRun(runId, FAILED_STATUS)

    override fun getRunOutcomes(runId: Int): List<SoundeoTrackOutcome> = transaction {
        outcomesFor(runId)
    }

    override fun findLatestRun(): SoundeoRunSnapshot? = transaction {
        val latest = SoundeoRunTable.selectAll()
            .orderBy(SoundeoRunTable.id to SortOrder.DESC)
            .limit(1)
            .map { it.toRunModel() }
            .firstOrNull()
            ?: return@transaction null
        SoundeoRunSnapshot(run = latest, outcomes = outcomesFor(latest.id))
    }

    private fun findOpenRunInTransaction(): SoundeoRun? = SoundeoRunTable.selectAll()
        .where { SoundeoRunTable.status eq OPEN_STATUS }
        .orderBy(SoundeoRunTable.id to SortOrder.ASC)
        .map { it.toRunModel() }
        .firstOrNull()

    private fun outcomesFor(runId: Int): List<SoundeoTrackOutcome> = SoundeoRunOutcomeTable.selectAll()
        .where { SoundeoRunOutcomeTable.run eq EntityID(runId, SoundeoRunTable) }
        .orderBy(SoundeoRunOutcomeTable.id to SortOrder.ASC)
        .map { it.toOutcomeModel() }

    private fun finishRun(runId: Int, status: String) {
        transaction {
            val updated = SoundeoRunTable.update({
                (SoundeoRunTable.id eq EntityID(runId, SoundeoRunTable)) and
                    (SoundeoRunTable.status eq OPEN_STATUS)
            }) {
                it[SoundeoRunTable.status] = status
                it[SoundeoRunTable.openRunKey] = null
                it[SoundeoRunTable.claimedAt] = null
                it[SoundeoRunTable.updatedAt] = LocalDateTime.now(clock)
            }
            check(updated == 1) { "Soundeo run $runId is not open" }
        }
    }

    private fun ResultRow.toConfig() = SoundeoConfig(
        sourcePlaylistId = this[SoundeoConfigTable.sourcePlaylistId],
        inSoundeoPlaylistId = this[SoundeoConfigTable.inSoundeoPlaylistId],
        notInSoundeoPlaylistId = this[SoundeoConfigTable.notInSoundeoPlaylistId],
    )

    private fun ResultRow.toRunModel() = SoundeoRun(
        id = this[SoundeoRunTable.id].value,
        status = SoundeoRunStatus.fromWire(this[SoundeoRunTable.status]),
        claimedAt = this[SoundeoRunTable.claimedAt],
    )

    private fun ResultRow.toOutcomeModel() = SoundeoTrackOutcome(
        spotifyId = this[SoundeoRunOutcomeTable.spotifyTrackId],
        name = this[SoundeoRunOutcomeTable.name],
        artists = sharedJsonMapper.readValue(
            this[SoundeoRunOutcomeTable.artists],
            List::class.java,
        ).map { it.toString() },
        outcome = SoundeoOutcome.fromWire(this[SoundeoRunOutcomeTable.outcome]),
        soundeoUrl = this[SoundeoRunOutcomeTable.soundeoUrl],
        reason = this[SoundeoRunOutcomeTable.reason],
        addedToDestination = this[SoundeoRunOutcomeTable.addedToDestination],
        removedFromSource = this[SoundeoRunOutcomeTable.removedFromSource],
    )

    private fun applyOutcome(
        update: org.jetbrains.exposed.v1.core.statements.UpdateBuilder<*>,
        runEntityId: EntityID<Int>,
        outcome: SoundeoTrackOutcome,
    ) {
        update[SoundeoRunOutcomeTable.run] = runEntityId
        update[SoundeoRunOutcomeTable.spotifyTrackId] = outcome.spotifyId
        update[SoundeoRunOutcomeTable.name] = outcome.name
        update[SoundeoRunOutcomeTable.artists] = sharedJsonMapper.writeValueAsString(outcome.artists)
        update[SoundeoRunOutcomeTable.outcome] = outcome.outcome.wireValue
        update[SoundeoRunOutcomeTable.soundeoUrl] = outcome.soundeoUrl
        update[SoundeoRunOutcomeTable.reason] = outcome.reason
        update[SoundeoRunOutcomeTable.addedToDestination] = outcome.addedToDestination
        update[SoundeoRunOutcomeTable.removedFromSource] = outcome.removedFromSource
    }

    companion object {
        private const val OPEN_STATUS = "open"
        private const val COMPLETE_STATUS = "complete"
        private const val FAILED_STATUS = "failed"
        private const val OPEN_RUN_KEY = 1
    }
}
