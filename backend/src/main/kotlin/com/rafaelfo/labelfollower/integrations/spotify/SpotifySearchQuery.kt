package com.rafaelfo.labelfollower.integrations.spotify

internal enum class SpotifySearchType(val value: String) {
    ALBUM("album"),
    TRACK("track"),
}

internal fun spotifySearchQuery(
    query: String,
    type: SpotifySearchType,
    offset: Int = 0,
): Map<String, String> {
    require(offset >= 0) { "Spotify search offset must be non-negative" }
    require(offset + SEARCH_MAX_LIMIT <= SEARCH_MAX_DEPTH) {
        "Spotify search offset + limit must not exceed $SEARCH_MAX_DEPTH"
    }
    return mapOf(
        "q" to query,
        "type" to type.value,
        "limit" to SEARCH_MAX_LIMIT.toString(),
        "offset" to offset.toString(),
    )
}

internal fun nextSearchOffset(currentOffset: Int, total: Int): Int? {
    val nextOffset = currentOffset + SEARCH_MAX_LIMIT
    return if (total > nextOffset && nextOffset + SEARCH_MAX_LIMIT <= SEARCH_MAX_DEPTH) {
        nextOffset
    } else {
        null
    }
}
