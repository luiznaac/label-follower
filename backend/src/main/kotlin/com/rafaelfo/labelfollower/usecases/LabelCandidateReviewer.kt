package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.CandidateStatus
import com.rafaelfo.labelfollower.models.LabelCandidate
import org.springframework.stereotype.Service

@Service
class LabelCandidateReviewer(
    private val ourInfoGateway: OurInfoGateway,
) {

    fun list(status: CandidateStatus = CandidateStatus.PENDING): List<LabelCandidate> =
        ourInfoGateway.getCandidates(status)

    fun confirm(
        candidateId: Int,
        addAlias: Boolean = true,
        addOwners: Boolean = true,
    ): LabelCandidate =
        ourInfoGateway.confirmCandidate(candidateId, addAlias = addAlias, addOwners = addOwners)

    fun reject(candidateId: Int): LabelCandidate =
        ourInfoGateway.decideCandidate(candidateId, CandidateStatus.REJECTED)
}
