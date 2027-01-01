package com.rafaelfo.labelfollower.models

data class NewReleases(
    val albums: Set<Album>,
    val tracks: Set<Track>,
)
