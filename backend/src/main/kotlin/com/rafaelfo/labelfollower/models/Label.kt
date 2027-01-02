package com.rafaelfo.labelfollower.models

data class Label(
    val canonicalName: String,
    val displayName: String,
    val aliases: Set<String> = emptySet(),
    val ownerKeys: Set<String> = emptySet(),
    val artistIds: Set<String> = emptySet(),
    val copyrights: Set<String> = emptySet(),
    val playlistId: String? = null,
) {

    val aliasKeys: Set<String>
        get() = aliases.map(LabelCanonicalization::canonicalKey).toSet()

    fun admits(reportedLabel: String): Boolean =
        membershipOf(reportedLabel = reportedLabel, reportedOwnerKeys = emptySet()) ==
            LabelMembership.Admitted

    fun membershipOf(reportedLabel: String, reportedOwnerKeys: Set<String>): LabelMembership {
        val aliasMatches = LabelCanonicalization.canonicalKey(reportedLabel) in aliasKeys
        val normalizedOwners = reportedOwnerKeys.map(LabelCanonicalization::ownerKey).toSet()
        val matchedOwners = ownerKeys.intersect(normalizedOwners)
        return when {
            aliasMatches -> LabelMembership.Admitted
            matchedOwners.isNotEmpty() -> LabelMembership.Candidate(matchedOwners)
            else -> LabelMembership.Unmatched
        }
    }

    fun accepting(release: AcceptedRelease): Label = copy(
        aliases = aliases + release.reportedLabel,
        ownerKeys = ownerKeys + release.ownerKeys,
        artistIds = artistIds + release.artistIds,
    )

    override fun toString(): String = "$displayName - ${copyrights.joinToString(" / ")}"

    companion object {
        fun seed(
            reportedLabel: String,
            copyrights: Set<String> = emptySet(),
            ownerKeys: Set<String> = emptySet(),
            artistIds: Set<String> = emptySet(),
        ): Label = Label(
            canonicalName = LabelCanonicalization.canonicalKey(reportedLabel),
            displayName = reportedLabel,
            aliases = setOf(reportedLabel),
            ownerKeys = ownerKeys,
            artistIds = artistIds,
            copyrights = copyrights,
        )
    }
}
