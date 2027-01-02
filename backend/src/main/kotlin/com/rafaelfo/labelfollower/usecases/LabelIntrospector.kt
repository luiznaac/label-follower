package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.NewReleases
import org.springframework.stereotype.Service

@Service
class LabelIntrospector(
    private val playlistRunGateway: PlaylistRunGateway,
    private val labelDiscoverer: LabelDiscoverer,
) {

    fun discoverNewReleasesFrom(label: Label): NewReleases {
        val acceptedAlbums = labelDiscoverer.discover(label).acceptedAlbums
        val deliveredIsrcs = playlistRunGateway.deliveredIsrcs(label)
        val newTracks = acceptedAlbums.flatMap { it.tracks }.filterNot { it.isrc in deliveredIsrcs }.toSet()
        val newIsrcs = newTracks.map { it.isrc }.toSet()
        val discoveredAlbums = acceptedAlbums.filter { album -> album.tracks.any { it.isrc in newIsrcs } }.toSet()
        return NewReleases(albums = discoveredAlbums, tracks = newTracks)
    }
}
