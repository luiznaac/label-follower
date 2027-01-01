package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.CandidateEvidence
import com.rafaelfo.labelfollower.models.CandidateStatus
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.LabelCandidate
import com.rafaelfo.labelfollower.models.Track

interface OurInfoGateway {

    fun getTracksFrom(label: Label): Set<Track>

    fun saveTracks(tracks: Set<Track>, label: Label)

    // Persists the label's signature — display name, alias set, owner set and artist roster —
    // plus its copyright metadata, additively: a re-save never removes members and never steals
    // an alias key owned by another label. Used to seed a label from its anchor and to grow it
    // from accepted releases or confirmed candidates.
    fun saveLabel(label: Label)

    fun getLabelBy(labelName: String): Label?

    fun getLabels(): Set<Label>

    fun recordCandidate(label: Label, evidence: CandidateEvidence): LabelCandidate

    fun getCandidates(status: CandidateStatus? = null): List<LabelCandidate>

    fun getCandidate(candidateId: Int): LabelCandidate?

    fun decideCandidate(candidateId: Int, status: CandidateStatus): LabelCandidate
}
