package com.rafaelfo.labelfollower.integrations.spotify

internal fun <T> fetchPaged(
    pageSize: Int,
    maxDepth: Int? = null,
    fetchPage: (offset: Int) -> Pair<List<T>, Int>,
): Set<T> {
    fun get(offset: Int): List<T> {
        val (items, total) = fetchPage(offset)
        val nextOffset = offset + pageSize
        val withinDepth = maxDepth == null || nextOffset + pageSize <= maxDepth
        return if (total > nextOffset && withinDepth) get(nextOffset) + items else items
    }
    return get(0).toSet()
}
