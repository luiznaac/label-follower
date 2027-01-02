package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.models.TrackInput
import com.rafaelfo.labelfollower.models.TrackLookup
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import org.springframework.stereotype.Service

data class ResolvedTrack(
    val isrc: String,
    val name: String,
    val spotifyId: String,
    val artists: List<String>,
)

data class LabelResolution(
    val track: ResolvedTrack,
    val label: Label,
    val followed: Boolean,
)

data class FollowedLabel(
    val label: Label,
    val recordedTrackCount: Int,
)

@Service
class LabelFollower(
    private val externalInfoGateway: ExternalInfoGateway,
    private val ourInfoGateway: OurInfoGateway,
    private val trackRecorder: TrackRecorder,
) {

    fun resolve(input: TrackInput): LabelResolution {
        val lookup = lookup(input)
        return LabelResolution(
            track = lookup.track.toResolvedTrack(lookup.artists),
            label = lookup.label,
            followed = ourInfoGateway.getLabelBy(lookup.label.canonicalName) != null,
        )
    }

    fun follow(input: TrackInput): FollowedLabel {
        val lookup = lookup(input)
        trackRecorder.record(lookup.label, emptySet())
        val stored = ourInfoGateway.getLabelBy(lookup.label.canonicalName) ?: lookup.label
        return FollowedLabel(stored, ourInfoGateway.recordedTrackCount(stored.canonicalName))
    }

    fun followedLabels(): List<FollowedLabel> = ourInfoGateway.getLabels()
        .map { FollowedLabel(it, ourInfoGateway.recordedTrackCount(it.canonicalName)) }
        .sortedBy { it.label.canonicalName }

    private fun lookup(input: TrackInput): TrackLookup = when (input) {
        is TrackInput.ByIsrc -> externalInfoGateway.findTrackBy(input.isrc.value)
        is TrackInput.BySpotifyId -> externalInfoGateway.findTrackBySpotifyId(input.spotifyId)
    } ?: throw ResourceNotFoundException()
}

private fun Track.toResolvedTrack(artists: List<String>): ResolvedTrack = ResolvedTrack(
    isrc = isrc,
    name = name,
    spotifyId = spotifyId,
    artists = artists,
)
