package com.rafaelfo.labelfollower.integrations.spotify.models

import com.rafaelfo.labelfollower.integrations.spotify.requiredPayloadField
import com.rafaelfo.labelfollower.integrations.spotify.responses.TrackItems
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.usecases.error.UpstreamInvalidPayloadException

data class SpotifyAlbum(
    val id: String? = null,
    val name: String? = null,
    val copyrights: List<SpotifyCopyrights?>? = emptyList(),
    val tracks: TrackItems? = null,
    val label: String? = null,
    val release_date: String? = null,
    val album_type: String? = null,
) {

    fun toLabel() = Label(
        name = cleanedLabelName(label.requiredPayloadField()),
        copyrights = copyrights.orEmpty()
            .mapNotNull { it?.text }
            .map { it.replace(regex = REGEX_FIRST_4_NUMBERS_FOLLOWED_BY_SPACE, replacement = "") }
            .toSet(),
    )

    fun requireId(): String = id.requiredPayloadField()

    fun requireName(): String = name.requiredPayloadField()

    fun requireAlbumType(): String = album_type.requiredPayloadField()

    fun requireReleaseDate(): String = release_date.requiredPayloadField()

    fun requireTrackItems(): List<SpotifyTrack> =
        tracks?.items?.filterNotNull() ?: throw UpstreamInvalidPayloadException()

    fun requireIdReleaseDateAndTracks(): SpotifyAlbum = also {
        requireId()
        requireName()
        requireAlbumType()
        requireReleaseDate()
        requireTrackItems()
    }

    private fun cleanedLabelName(label: String): String {
        var cleanedName = label
        WORDS_TO_IGNORE.forEach { cleanedName = cleanedName.replace(it, "", ignoreCase = true) }
        return cleanedName.replace(Regex("\\s+"), " ").trim()
    }

    companion object {
        private val REGEX_FIRST_4_NUMBERS_FOLLOWED_BY_SPACE = Regex("(^)\\d{4}\\s+")
        private val WORDS_TO_IGNORE = setOf("records", "recordings")
    }
}
