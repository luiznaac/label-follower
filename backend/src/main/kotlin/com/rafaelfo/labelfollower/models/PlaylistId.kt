package com.rafaelfo.labelfollower.models

import com.rafaelfo.labelfollower.usecases.error.InvalidArgumentException

/**
 * A Spotify playlist identifier — the raw 22-character alphanumeric id, never a share URL.
 * The SPA parses pasted playlist IDs-or-URLs into the id before calling the API.
 */
data class PlaylistId private constructor(val value: String) {

    companion object {
        private val PATTERN = Regex("^[A-Za-z0-9]{22}$")

        fun parse(raw: String, field: String? = null): PlaylistId {
            val normalized = raw.trim()
            if (!PATTERN.matches(normalized)) throw InvalidArgumentException(field = field)
            return PlaylistId(normalized)
        }
    }
}
