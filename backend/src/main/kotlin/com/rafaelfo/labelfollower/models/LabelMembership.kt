package com.rafaelfo.labelfollower.models

// The matching rule from ADR 0002: an exact normalized alias match auto-admits a release, an
// exact normalized P-type owner match only proposes a confirmation candidate, and fuzzy or
// contains matching is never used.
sealed interface LabelMembership {
    data object Admitted : LabelMembership

    data class Candidate(val ownerKeys: Set<String>) : LabelMembership

    data object Unmatched : LabelMembership
}
