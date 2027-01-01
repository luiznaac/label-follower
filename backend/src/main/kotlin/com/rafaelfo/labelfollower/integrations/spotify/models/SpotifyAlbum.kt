package com.rafaelfo.labelfollower.integrations.spotify.models

import com.rafaelfo.labelfollower.integrations.spotify.requiredPayloadField
import com.rafaelfo.labelfollower.integrations.spotify.responses.TrackItems
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.LabelCanonicalization
import com.rafaelfo.labelfollower.usecases.error.UpstreamInvalidPayloadException

data class SpotifyAlbum(
    val id: String? = null,
    val name: String? = null,
    val artists: List<SpotifyArtist?>? = emptyList(),
    val copyrights: List<SpotifyCopyrights?>? = emptyList(),
    val tracks: TrackItems? = null,
    val label: String? = null,
    val release_date: String? = null,
    val album_type: String? = null,
) {

    fun toLabel(additionalArtistIds: Set<String> = emptySet()) = Label.seed(
        reportedLabel = requireLabel(),
        copyrights = copyrights.orEmpty().mapNotNull { it?.text }.toSet(),
        ownerKeys = ownerKeys(),
        artistIds = artistIds() + additionalArtistIds,
    )

    fun requireId(): String = id.requiredPayloadField()

    fun requireName(): String = name.requiredPayloadField()

    fun requireAlbumType(): String = album_type.requiredPayloadField()

    fun requireReleaseDate(): String = release_date.requiredPayloadField()

    fun requireLabel(): String = label.requiredPayloadField()

    fun requireTrackItems(): List<SpotifyTrack> =
        tracks?.items?.filterNotNull() ?: throw UpstreamInvalidPayloadException()

    fun requireIdReleaseDateAndTracks(): SpotifyAlbum = also {
        requireId()
        requireName()
        requireAlbumType()
        requireReleaseDate()
        requireTrackItems()
    }

    fun artistIds(): Set<String> =
        artists.artistIds() + tracks?.items.orEmpty().filterNotNull().flatMap { it.artistIds() }.toSet()

    fun artistNames(): List<String> =
        (artists.artistNames() + tracks?.items.orEmpty().filterNotNull().flatMap { it.artistNames() }).distinct()

    fun ownerKeys(): Set<String> =
        copyrights.orEmpty()
            .filter { it?.type.equals("P", ignoreCase = true) }
            .mapNotNull { it?.text }
            .map(LabelCanonicalization::ownerKey)
            .filter { it.isNotBlank() }
            .toSet()
}
