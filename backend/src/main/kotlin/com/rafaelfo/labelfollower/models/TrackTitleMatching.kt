package com.rafaelfo.labelfollower.models

import java.text.Normalizer
import java.util.Locale

data class TrackSearchRow(
    val artistLine: String,
    val title: String,
    val url: String,
)

data class TrackRowText(
    val artistLine: String,
    val title: String,
)

/**
 * Pure normalization and match rule for comparing a Spotify track against a catalog search row.
 */
object TrackTitleMatching {

    private val COMBINING_MARKS = Regex("\\p{M}+")
    private val FEAT_CREDIT = Regex("\\b(?:feat|ft|featuring)\\b.*$", RegexOption.IGNORE_CASE)
    private val BRACKET_GROUP = Regex("[\\[(\\{][^\\[\\](){}]*[\\])}]")
    private val NON_ALPHANUMERIC = Regex("[^\\p{L}\\p{N}]+")
    private val WHITESPACE = Regex("\\s+")
    private const val ROW_SEPARATOR = " - "

    fun normalize(raw: String): String {
        val folded = Normalizer.normalize(raw, Normalizer.Form.NFD)
            .replace(COMBINING_MARKS, "")
            .lowercase(Locale.ROOT)
            .replace(FEAT_CREDIT, " ")
        return folded
            .replace(NON_ALPHANUMERIC, " ")
            .trim()
            .replace(WHITESPACE, " ")
    }

    fun baseTitle(rawTitle: String): String {
        var current = rawTitle
        while (true) {
            val stripped = current.replace(BRACKET_GROUP, "")
            if (stripped == current) break
            current = stripped
        }
        return current.trim().replace(WHITESPACE, " ")
    }

    fun splitRowText(raw: String): TrackRowText? {
        val separatorIndex = raw.indexOf(ROW_SEPARATOR)
        if (separatorIndex <= 0) return null
        val artistLine = raw.substring(0, separatorIndex).trim()
        val title = raw.substring(separatorIndex + ROW_SEPARATOR.length).trim()
        return if (artistLine.isEmpty() || title.isEmpty()) null else TrackRowText(artistLine, title)
    }

    fun parseArtists(artistLine: String): List<String> =
        artistLine.split(",")
            .map(::normalize)
            .filter(String::isNotEmpty)
            .distinct()

    fun matches(trackTitle: String, trackArtists: List<String>, row: TrackSearchRow): Boolean {
        val trackBase = normalizedBaseTitle(trackTitle)
        val rowBase = normalizedBaseTitle(row.title)
        if (trackBase.isEmpty() || trackBase != rowBase) return false
        val trackArtistKeys = trackArtists.map(::normalize).filter(String::isNotEmpty).toSet()
        return parseArtists(row.artistLine).any { it in trackArtistKeys }
    }

    fun firstMatch(
        trackTitle: String,
        trackArtists: List<String>,
        rows: List<TrackSearchRow>,
    ): TrackSearchRow? = rows.firstOrNull { matches(trackTitle, trackArtists, it) }

    private fun normalizedBaseTitle(rawTitle: String): String = normalize(baseTitle(rawTitle))
}
