package com.rafaelfo.labelfollower.integrations.soundeo

import com.rafaelfo.labelfollower.models.TrackSearchRow
import com.rafaelfo.labelfollower.models.TrackTitleMatching
import okhttp3.HttpUrl.Companion.toHttpUrl

object SoundeoSearchParser {

    private val TRACK_LIST = Regex("(?is)class\\s*=\\s*[\"'][^\"']*\\btracklist\\b[^\"']*[\"']")
    private val TRACK_ITEM_START = Regex(
        "(?is)<div\\b[^>]*class\\s*=\\s*[\"'][^\"']*\\btrackitem\\b[^\"']*[\"'][^>]*>",
    )
    private val ANCHOR = Regex("(?is)<a\\b[^>]*href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</a>")
    private val TAGS = Regex("(?s)<[^>]+>")
    private val TRACK_PATH = Regex("^/track/.+\\.html$")
    private val WHITESPACE = Regex("\\s+")

    fun parse(baseUri: String, html: String): List<TrackSearchRow>? {
        if (!TRACK_LIST.containsMatchIn(html)) return null
        val starts = TRACK_ITEM_START.findAll(html).toList()
        val rows = starts.mapIndexedNotNull { index, start ->
            val blockEnd = starts.getOrNull(index + 1)?.range?.first ?: html.length
            parseRow(baseUri, html.substring(start.range.last + 1, blockEnd))
        }
        return if (rows.isEmpty() && starts.isNotEmpty()) null else rows
    }

    private fun parseRow(baseUri: String, block: String): TrackSearchRow? =
        ANCHOR.findAll(block).firstNotNullOfOrNull { anchor -> parseAnchor(baseUri, anchor) }

    private fun parseAnchor(baseUri: String, anchor: MatchResult): TrackSearchRow? {
        val resolved = baseUri.toHttpUrl().resolve(anchor.groupValues[1])
            ?.takeIf { url -> TRACK_PATH.matches(url.encodedPath) }
        val rawText = decodeEntities(anchor.groupValues[2].replace(TAGS, " "))
            .replace(WHITESPACE, " ")
            .trim()
        val rowText = TrackTitleMatching.splitRowText(rawText)
        return if (resolved == null || rowText == null) {
            null
        } else {
            TrackSearchRow(
                artistLine = rowText.artistLine,
                title = rowText.title,
                url = resolved.toString(),
            )
        }
    }

    private fun decodeEntities(raw: String): String =
        raw.replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
}
