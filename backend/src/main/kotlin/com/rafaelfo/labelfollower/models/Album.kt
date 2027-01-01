package com.rafaelfo.labelfollower.models

data class Album(
    val albumId: String,
    val name: String,
    val releaseDate: ReleaseDate,
    val albumType: String,
    val tracks: Set<Track>,
)
