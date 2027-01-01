package com.rafaelfo.labelfollower.integrations.database

import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.LabelCanonicalization
import org.jetbrains.exposed.v1.core.eq
import java.time.Clock
import java.time.LocalDateTime

internal fun findOrCreateLabel(label: Label, clock: Clock): LabelEntity {
    val entity = LabelEntity.find { LabelTable.canonicalName eq label.canonicalName }.firstOrNull()
        ?: LabelEntity.new {
            canonicalName = label.canonicalName
            displayName = label.displayName
            createdAt = LocalDateTime.now(clock)
        }

    addAliases(entity, label.aliases, clock)
    addOwners(entity, label.ownerKeys, clock)
    addArtists(entity, label.artistIds, clock)
    addCopyrights(entity, label.copyrights, clock)

    return entity
}

internal fun addAliases(entity: LabelEntity, aliases: Set<String>, clock: Clock) {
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

internal fun addOwners(entity: LabelEntity, ownerKeys: Set<String>, clock: Clock) {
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

internal fun addArtists(entity: LabelEntity, artistIds: Set<String>, clock: Clock) {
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

internal fun addCopyrights(entity: LabelEntity, copyrights: Set<String>, clock: Clock) {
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
