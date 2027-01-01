package com.rafaelfo.labelfollower.integrations.spotify.models

import com.rafaelfo.labelfollower.integrations.spotify.requiredPayloadField
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.usecases.error.UpstreamInvalidPayloadException

data class SpotifyTrack(
    val id: String? = null,
    val name: String? = null,
    val artists: Set<SpotifyArtist?>? = emptySet(),
    val album: SpotifyAlbum? = null,
    val external_ids: SpotifyExternalIds? = null,
) {

    fun toTrack() = Track(
        name = name.requiredPayloadField(),
        isrc = external_ids?.isrc.requiredPayloadField(),
        spotifyId = id.requiredPayloadField(),
    )

    fun requireId(): String = id.requiredPayloadField()

    fun requireAlbumId(): String =
        album?.requireId() ?: throw UpstreamInvalidPayloadException()

    internal fun artistIds(): Set<String> = artists.artistIds()

    internal fun artistNames(): List<String> = artists.artistNames()
}

data class SpotifyExternalIds(
    val isrc: String? = null,
)
