package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.NewReleases
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.models.TrackLookup
import org.springframework.stereotype.Service

@Service
class LabelIntrospector(
    private val ourInfoGateway: OurInfoGateway,
    private val playlistRunGateway: PlaylistRunGateway,
    private val labelDiscoverer: LabelDiscoverer,
    private val trackRecorder: TrackRecorder,
) {

    fun discoverNewTracksFrom(lookup: TrackLookup): Set<Track> =
        discoverNewTracksFrom(resolvedLabel(lookup))

    fun discoverNewReleasesFrom(label: Label): NewReleases {
        val acceptedAlbums = labelDiscoverer.discover(label).acceptedAlbums
        val deliveredIsrcs = playlistRunGateway.deliveredIsrcs(label)
        val newTracks = acceptedAlbums.flatMap { it.tracks }.filterNot { it.isrc in deliveredIsrcs }.toSet()
        val newIsrcs = newTracks.map { it.isrc }.toSet()
        val discoveredAlbums = acceptedAlbums.filter { album -> album.tracks.any { it.isrc in newIsrcs } }.toSet()
        return NewReleases(albums = discoveredAlbums, tracks = newTracks)
    }

    fun discoverNewTracksFrom(label: Label): Set<Track> {
        val newReleases = discoverNewReleasesFrom(label)
        if (newReleases.tracks.isNotEmpty()) {
            trackRecorder.record(label, newReleases.albums)
        }
        return newReleases.tracks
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
