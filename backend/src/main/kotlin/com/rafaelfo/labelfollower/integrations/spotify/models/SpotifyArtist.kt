package com.rafaelfo.labelfollower.integrations.spotify.models

data class SpotifyArtist(
    val id: String? = null,
    val name: String? = null,
)

internal fun Iterable<SpotifyArtist?>?.artistIds(): Set<String> =
    (this ?: emptyList()).mapNotNull { it?.id }.filter { it.isNotBlank() }.toSet()

internal fun Iterable<SpotifyArtist?>?.artistNames(): List<String> =
    (this ?: emptyList()).mapNotNull { it?.name }.filter { it.isNotBlank() }.distinct()
