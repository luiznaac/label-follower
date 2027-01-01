package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.models.TrackLookup
import org.springframework.stereotype.Service
import java.time.Clock

@Service
class LabelIntrospector(
    private val externalInfoGateway: ExternalInfoGateway,
    private val ourInfoGateway: OurInfoGateway,
    private val catalogWindow: CatalogWindow,
    private val clock: Clock,
) {

    fun discoverNewTracksFrom(lookup: TrackLookup): Set<Track> =
        discoverNewTracksFrom(resolvedLabel(lookup))

    fun discoverNewTracksFrom(label: Label): Set<Track> {
        val labelTracks = recentTracksFrom(label)
        val ourTracks = ourInfoGateway.getTracksFrom(label).map { it.isrc }

        return labelTracks.filterNot { ourTracks.contains(it.isrc) }.toSet().also {
            ourInfoGateway.saveTracks(it, label)
        }
    }

    fun introspectFrom(lookup: TrackLookup): Set<Track> = recentTracksFrom(resolvedLabel(lookup))

    private fun recentTracksFrom(label: Label): Set<Track> =
        externalInfoGateway.getAlbumsFrom(label, catalogWindow.interval(clock))
            .flatMap { it.tracks }
            .toSet()

    private fun resolvedLabel(lookup: TrackLookup): Label =
        ourInfoGateway.getLabelBy(lookup.label.canonicalName)?.run {
            copy(copyrights = copyrights + lookup.label.copyrights)
        } ?: lookup.label
}
