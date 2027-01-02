package com.rafaelfo.labelfollower.models

import com.rafaelfo.labelfollower.usecases.error.InvalidArgumentException
import java.net.URI
import java.net.URISyntaxException

/**
 * The user input that identifies a track to resolve: either an ISRC (normalized and validated by
 * [Isrc]) or a Spotify track link (`https://open.spotify.com/track/{id}`, with optional locale
 * prefix and query parameters, or the `spotify:track:{id}` URI). Malformed input is reported as
 * [InvalidArgumentException].
 */
sealed interface TrackInput {
    data class ByIsrc(val isrc: Isrc) : TrackInput

    data class BySpotifyId(val spotifyId: String) : TrackInput

    companion object {
        private const val SPOTIFY_URI_PREFIX = "spotify:track:"
        private const val SPOTIFY_HOST = "open.spotify.com"
        private const val TRACK_SEGMENT = "track"
        private val TRACK_ID = Regex("^[A-Za-z0-9][A-Za-z0-9-]*$")
        private val LOCALE_SEGMENT =
            Regex("^(intl-[a-z]{2}(-[a-z]{2})?|[a-z]{2}(-[a-z]{2})?)$", RegexOption.IGNORE_CASE)

        fun parse(raw: String): TrackInput {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) throw InvalidArgumentException()
            return spotifyUriId(trimmed)?.let(::BySpotifyId)
                ?: spotifyUrlId(trimmed)?.let(::BySpotifyId)
                ?: ByIsrc(Isrc.parse(trimmed))
        }

        private fun spotifyUriId(raw: String): String? {
            if (!raw.startsWith(SPOTIFY_URI_PREFIX, ignoreCase = true)) return null
            return validTrackId(raw.substring(SPOTIFY_URI_PREFIX.length))
        }

        private fun spotifyUrlId(raw: String): String? {
            if (!raw.hasHttpScheme()) return null
            val uri = parseUri(raw)
            if (uri.host?.equals(SPOTIFY_HOST, ignoreCase = true) != true) return null
            return validTrackId(trackSegment(uri))
        }

        private fun String.hasHttpScheme(): Boolean =
            startsWith("https://", ignoreCase = true) || startsWith("http://", ignoreCase = true)

        private fun parseUri(raw: String): URI = try {
            URI(raw)
        } catch (expected: URISyntaxException) {
            throw InvalidArgumentException(cause = expected)
        }

        private fun trackSegment(uri: URI): String {
            val segments = uri.rawPath.orEmpty().split('/').filter { it.isNotEmpty() }
            return when {
                segments.size == 2 && segments[0].equals(TRACK_SEGMENT, ignoreCase = true) ->
                    segments[1]
                segments.size == 3 &&
                    LOCALE_SEGMENT.matches(segments[0]) &&
                    segments[1].equals(TRACK_SEGMENT, ignoreCase = true) ->
                    segments[2]
                else -> throw InvalidArgumentException()
            }
        }

        private fun validTrackId(candidate: String): String {
            if (!TRACK_ID.matches(candidate)) throw InvalidArgumentException()
            return candidate
        }
    }
}
