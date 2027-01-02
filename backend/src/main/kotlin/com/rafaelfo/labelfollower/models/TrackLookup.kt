package com.rafaelfo.labelfollower.models

data class TrackLookup(
    val track: Track,
    val label: Label,
    val artists: List<String> = emptyList(),
)
