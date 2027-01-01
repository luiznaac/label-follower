package com.rafaelfo.labelfollower.integrations.database

import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.LabelCanonicalization
import com.rafaelfo.labelfollower.usecases.OurInfoGateway
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.springframework.stereotype.Component

@Component
class OurInfoGatewayImpl : OurInfoGateway {

    override fun knownTrackIsrcs(canonicalKey: String): Set<String> = transaction {
        val labelId = LabelTable.selectAll()
            .where { LabelTable.canonicalName eq canonicalKey }
            .map { it[LabelTable.id] }
            .firstOrNull()
            ?: return@transaction emptySet()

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

    override fun getLabelBy(labelName: String): Label? = transaction {
        val canonicalName = LabelCanonicalization.canonicalKey(labelName)
        val entity = LabelEntity.find { LabelTable.canonicalName eq canonicalName }.firstOrNull()
            ?: return@transaction null
        toModels(listOf(entity)).single()
    }

    override fun getLabels(): Set<Label> = transaction {
        toModels(LabelEntity.all().toList())
    }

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
            )
        }.toSet()
    }
}
