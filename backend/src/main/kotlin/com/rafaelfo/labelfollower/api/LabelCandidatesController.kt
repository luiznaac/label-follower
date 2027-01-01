package com.rafaelfo.labelfollower.api

import com.rafaelfo.labelfollower.models.CandidateStatus
import com.rafaelfo.labelfollower.models.CandidateTriggerSource
import com.rafaelfo.labelfollower.models.LabelCandidate
import com.rafaelfo.labelfollower.usecases.LabelCandidateReviewer
import com.rafaelfo.labelfollower.usecases.error.InvalidArgumentException
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/label/candidates")
class LabelCandidatesController(
    private val reviewer: LabelCandidateReviewer,
) {

    @GetMapping
    fun list(@RequestParam(required = false) status: String?): List<LabelCandidateResponse> {
        val candidates = if (status == null) reviewer.list() else reviewer.list(parseStatus(status))
        return candidates.map(LabelCandidateResponse::fromDomain)
    }

    @PostMapping("/{id}/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun confirm(
        @PathVariable id: Int,
        @RequestBody(required = false) request: ConfirmCandidateRequest?,
    ) {
        reviewer.confirm(
            candidateId = id,
            addAlias = request?.addAlias ?: true,
            addOwners = request?.addOwners ?: true,
        )
    }

    @PostMapping("/{id}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun reject(@PathVariable id: Int) {
        reviewer.reject(id)
    }

    private fun parseStatus(raw: String): CandidateStatus =
        when (raw.trim().lowercase()) {
            "pending" -> CandidateStatus.PENDING
            "accepted" -> CandidateStatus.ACCEPTED
            "rejected" -> CandidateStatus.REJECTED
            else -> throw InvalidArgumentException()
        }
}

data class ConfirmCandidateRequest(
    val addAlias: Boolean = true,
    val addOwners: Boolean = true,
)

data class LabelCandidateResponse(
    val id: Int,
    val label: String,
    val albumName: String,
    val artists: String,
    val releaseDate: String,
    val spotifyAlbumId: String,
    val spotifyTrackId: String?,
    val trackName: String?,
    val reportedLabel: String,
    val ownerKeys: Set<String>,
    val triggerSource: String,
    val status: String,
) {

    companion object {
        fun fromDomain(candidate: LabelCandidate): LabelCandidateResponse = LabelCandidateResponse(
            id = candidate.id,
            label = candidate.labelDisplayName,
            albumName = candidate.evidence.albumName,
            artists = candidate.evidence.artists,
            releaseDate = candidate.evidence.releaseDate,
            spotifyAlbumId = candidate.evidence.spotifyAlbumId,
            spotifyTrackId = candidate.evidence.spotifyTrackId,
            trackName = candidate.evidence.trackName,
            reportedLabel = candidate.evidence.reportedLabel,
            ownerKeys = candidate.evidence.ownerKeys,
            triggerSource = candidate.evidence.triggerSource.toWire(),
            status = candidate.status.toWire(),
        )
    }
}

private fun CandidateTriggerSource.toWire(): String = when (this) {
    CandidateTriggerSource.OWNER -> "owner"
    CandidateTriggerSource.ARTIST -> "artist"
    CandidateTriggerSource.SEARCH -> "search"
}

private fun CandidateStatus.toWire(): String = when (this) {
    CandidateStatus.PENDING -> "pending"
    CandidateStatus.ACCEPTED -> "accepted"
    CandidateStatus.REJECTED -> "rejected"
}
