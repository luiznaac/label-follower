package com.rafaelfo.labelfollower.models

import com.rafaelfo.labelfollower.usecases.error.InvalidArgumentException

/**
 * ISRC — International Standard Recording Code. The canonical form is the compact 12-character
 * uppercase code; [parse] normalizes user input before validating the structure.
 */
data class Isrc private constructor(val value: String) {

    companion object {
        private val PATTERN = Regex("^[A-Z]{2}[A-Z0-9]{3}[0-9]{7}$")
        private val LABEL_PREFIX = Regex("^ISRC[\\s:-]+", RegexOption.IGNORE_CASE)
        private val SEPARATORS = Regex("[\\s-]+")

        fun parse(raw: String): Isrc = validated(raw).let(::Isrc)

        fun from(raw: String): Isrc = parse(raw)

        fun of(raw: String): Isrc = parse(raw)

        fun normalize(raw: String): String = raw.trim()
            .replace(LABEL_PREFIX, "")
            .replace(SEPARATORS, "")
            .uppercase()

        fun isValid(raw: String): Boolean = PATTERN.matches(normalize(raw))

        private fun validated(raw: String): String {
            val normalized = normalize(raw)
            if (!PATTERN.matches(normalized)) throw InvalidArgumentException()
            return normalized
        }
    }
}
