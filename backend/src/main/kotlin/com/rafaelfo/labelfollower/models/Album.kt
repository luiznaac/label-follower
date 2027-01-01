package com.rafaelfo.labelfollower.models

data class Album(
    val albumId: String,
    val name: String,
    val releaseDate: ReleaseDate,
    val albumType: String,
    val tracks: Set<Track>,
    val reportedLabel: String,
    val ownerKeys: Set<String>,
    val artistIds: Set<String>,
    val artistNames: List<String>,
)
