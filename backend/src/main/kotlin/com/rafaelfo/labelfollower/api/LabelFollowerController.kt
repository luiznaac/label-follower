package com.rafaelfo.labelfollower.api

import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.TrackInput
import com.rafaelfo.labelfollower.usecases.FollowedLabel
import com.rafaelfo.labelfollower.usecases.LabelFollower
import com.rafaelfo.labelfollower.usecases.LabelResolution
import com.rafaelfo.labelfollower.usecases.ResolvedTrack
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/label")
class LabelFollowerController(
    private val labelFollower: LabelFollower,
) {

    @GetMapping("/resolve")
    fun resolve(@RequestParam input: String): ResolveLabelResponse =
        ResolveLabelResponse.fromDomain(labelFollower.resolve(TrackInput.parse(input)))

    @PostMapping("/follow")
    fun follow(@RequestBody request: FollowLabelRequest): FollowedLabelResponse =
        FollowedLabelResponse.fromDomain(labelFollower.follow(TrackInput.parse(request.input)))

    @GetMapping("/followed")
    fun followed(): List<FollowedLabelResponse> =
        labelFollower.followedLabels().map(FollowedLabelResponse::fromDomain)
}

data class FollowLabelRequest(
    val input: String,
)

data class ResolveLabelResponse(
    val track: ResolvedTrackResponse,
    val label: LabelSignatureResponse,
    val followed: Boolean,
) {

    companion object {
        fun fromDomain(resolution: LabelResolution): ResolveLabelResponse = ResolveLabelResponse(
            track = ResolvedTrackResponse.fromDomain(resolution.track),
            label = LabelSignatureResponse.fromDomain(resolution.label),
            followed = resolution.followed,
        )
    }
}

data class ResolvedTrackResponse(
    val isrc: String,
    val name: String,
    val spotifyId: String,
    val artists: List<String>,
) {

    companion object {
        fun fromDomain(track: ResolvedTrack): ResolvedTrackResponse = ResolvedTrackResponse(
            isrc = track.isrc,
            name = track.name,
            spotifyId = track.spotifyId,
            artists = track.artists,
        )
    }
}

data class LabelSignatureResponse(
    val displayName: String,
    val aliases: List<String>,
    val ownerKeys: List<String>,
    val artists: List<String>,
) {

    companion object {
        fun fromDomain(label: Label): LabelSignatureResponse = LabelSignatureResponse(
            displayName = label.displayName,
            aliases = label.aliases.sorted(),
            ownerKeys = label.ownerKeys.sorted(),
            artists = label.artistIds.sorted(),
        )
    }
}

data class FollowedLabelResponse(
    val displayName: String,
    val aliases: List<String>,
    val ownerKeys: List<String>,
    val artists: List<String>,
    val recordedTrackCount: Int,
) {

    companion object {
        fun fromDomain(followed: FollowedLabel): FollowedLabelResponse {
            val signature = LabelSignatureResponse.fromDomain(followed.label)
            return FollowedLabelResponse(
                displayName = signature.displayName,
                aliases = signature.aliases,
                ownerKeys = signature.ownerKeys,
                artists = signature.artists,
                recordedTrackCount = followed.recordedTrackCount,
            )
        }
    }
}
