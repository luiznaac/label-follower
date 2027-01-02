package com.rafaelfo.labelfollower.integrations.spotify

internal object SpotifyScopes {

    private val REQUIRED_PLAYLIST_READ_SCOPES = setOf(
        "playlist-read-private",
        "playlist-read-collaborative",
    )
    private val WHITESPACE = Regex("\\s+")

    fun hasPlaylistRead(grantedScopes: String): Boolean {
        val granted = grantedScopes.split(WHITESPACE).filter { it.isNotBlank() }.toSet()
        return granted.containsAll(REQUIRED_PLAYLIST_READ_SCOPES)
    }
}
