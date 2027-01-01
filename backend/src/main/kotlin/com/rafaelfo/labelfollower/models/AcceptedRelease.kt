package com.rafaelfo.labelfollower.models

// The evidence an accepted release contributes to a label signature: the reported album.label
// string joins the alias set, the normalized owner keys join the owner set, and the album and
// track artists join the accepted artist roster.
data class AcceptedRelease(
    val reportedLabel: String,
    val ownerKeys: Set<String> = emptySet(),
    val artistIds: Set<String> = emptySet(),
)
