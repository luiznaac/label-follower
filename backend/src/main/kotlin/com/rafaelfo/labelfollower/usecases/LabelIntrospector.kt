package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.models.TrackLookup
import org.springframework.stereotype.Service

@Service
class LabelIntrospector(
    private val ourInfoGateway: OurInfoGateway,
    private val labelDiscoverer: LabelDiscoverer,
    private val trackRecorder: TrackRecorder,
) {

    fun discoverNewTracksFrom(lookup: TrackLookup): Set<Track> =
        discoverNewTracksFrom(resolvedLabel(lookup))

    fun discoverNewTracksFrom(label: Label): Set<Track> {
        val acceptedAlbums = labelDiscoverer.discover(label).acceptedAlbums
        val knownIsrcs = ourInfoGateway.knownTrackIsrcs(label.canonicalName)
        val newTracks = acceptedAlbums.flatMap { it.tracks }.filterNot { it.isrc in knownIsrcs }.toSet()
        if (newTracks.isNotEmpty()) {
            val newIsrcs = newTracks.map { it.isrc }.toSet()
            val discoveredAlbums = acceptedAlbums.filter { album -> album.tracks.any { it.isrc in newIsrcs } }.toSet()
            trackRecorder.record(label, discoveredAlbums)
        }
        return newTracks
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
