package com.rafaelfo.labelfollower.models

enum class CandidateStatus { PENDING, ACCEPTED, REJECTED }

enum class CandidateTriggerSource { OWNER, ARTIST, SEARCH }

data class CandidateEvidence(
    val spotifyAlbumId: String,
    val spotifyTrackId: String?,
    val albumName: String,
    val artists: String,
    val releaseDate: String,
    val trackName: String?,
    val reportedLabel: String,
    val ownerKeys: Set<String>,
    val triggerSource: CandidateTriggerSource,
)

data class LabelCandidate(
    val id: Int,
    val labelCanonicalName: String,
    val labelDisplayName: String,
    val evidence: CandidateEvidence,
    val status: CandidateStatus,
)
