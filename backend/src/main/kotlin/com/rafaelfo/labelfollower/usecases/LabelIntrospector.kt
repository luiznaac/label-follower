package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Album
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.models.TrackLookup
import org.springframework.stereotype.Service
import java.time.Clock

@Service
class LabelIntrospector(
    private val externalInfoGateway: ExternalInfoGateway,
    private val ourInfoGateway: OurInfoGateway,
    private val trackRecorder: TrackRecorder,
    private val catalogWindow: CatalogWindow,
    private val clock: Clock,
) {

    fun discoverNewTracksFrom(lookup: TrackLookup): Set<Track> =
        discoverNewTracksFrom(resolvedLabel(lookup))

    fun discoverNewTracksFrom(label: Label): Set<Track> {
        val albums = recentAlbumsFrom(label)
        val knownIsrcs = ourInfoGateway.knownTrackIsrcs(label.canonicalName)
        val newTracks = albums.flatMap { it.tracks }.filterNot { it.isrc in knownIsrcs }.toSet()
        if (newTracks.isNotEmpty()) {
            val newIsrcs = newTracks.map { it.isrc }.toSet()
            val discoveredAlbums = albums
                .filter { album -> album.tracks.any { track -> track.isrc in newIsrcs } }
                .toSet()
            trackRecorder.record(label, discoveredAlbums)
        }
        return newTracks
    }

    fun introspectFrom(lookup: TrackLookup): Set<Track> = recentTracksFrom(resolvedLabel(lookup))

    private fun recentTracksFrom(label: Label): Set<Track> =
        recentAlbumsFrom(label).flatMap { it.tracks }.toSet()

    private fun recentAlbumsFrom(label: Label): Set<Album> =
        externalInfoGateway.getAlbumsFrom(label, catalogWindow.interval(clock))

    private fun resolvedLabel(lookup: TrackLookup): Label =
        ourInfoGateway.getLabelBy(lookup.label.canonicalName)?.run {
            copy(copyrights = copyrights + lookup.label.copyrights)
        } ?: lookup.label
}
