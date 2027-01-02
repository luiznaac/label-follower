package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.CandidateEvidence
import com.rafaelfo.labelfollower.models.CandidateStatus
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.LabelCandidate

// View of our own persisted label/track data. Reads are side-effect free; label and track writes
// live on the TrackRecorder write path. Candidate evidence persistence (record/decide) lives here
// for label discovery, deduplicated by label + album and sticky once decided.
interface OurInfoGateway {

    fun knownTrackIsrcs(canonicalKey: String): Set<String>

    fun recordedTrackCount(canonicalKey: String): Int

    fun getLabelBy(labelName: String): Label?

    fun getLabels(): Set<Label>

    fun setLabelPlaylistId(canonicalKey: String, playlistId: String)

    fun clearLabelPlaylistId(canonicalKey: String)

    fun recordCandidate(label: Label, evidence: CandidateEvidence): LabelCandidate

    fun getCandidates(status: CandidateStatus? = null): List<LabelCandidate>

    fun getCandidate(candidateId: Int): LabelCandidate?

    fun confirmCandidate(candidateId: Int, addAlias: Boolean, addOwners: Boolean): LabelCandidate

    fun decideCandidate(candidateId: Int, status: CandidateStatus): LabelCandidate
}
