package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.models.TrackLookup
import org.springframework.stereotype.Service

@Service
class LabelIntrospector(
    private val ourInfoGateway: OurInfoGateway,
    private val labelDiscoverer: LabelDiscoverer,
) {

    fun discoverNewTracksFrom(lookup: TrackLookup): Set<Track> =
        discoverNewTracksFrom(resolvedLabel(lookup))

    fun discoverNewTracksFrom(label: Label): Set<Track> {
        val labelTracks = labelDiscoverer.discover(label).acceptedAlbums
            .flatMap { it.tracks }
            .toSet()
        val ourTracks = ourInfoGateway.getTracksFrom(label).map { it.isrc }

        return labelTracks.filterNot { ourTracks.contains(it.isrc) }.toSet().also {
            ourInfoGateway.saveTracks(it, label)
        }
    }

    fun introspectFrom(lookup: TrackLookup): Set<Track> =
        labelDiscoverer.catalogFrom(resolvedLabel(lookup))
            .flatMap { it.tracks }
            .toSet()

    private fun resolvedLabel(lookup: TrackLookup): Label =
        ourInfoGateway.getLabelBy(lookup.label.canonicalName)?.run {
            copy(copyrights = copyrights + lookup.label.copyrights)
        } ?: lookup.label
}
