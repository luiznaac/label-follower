package com.rafaelfo.labelfollower.api

import com.rafaelfo.labelfollower.models.PlaylistRef
import com.rafaelfo.labelfollower.usecases.SoundeoConfigView
import com.rafaelfo.labelfollower.usecases.SoundeoPlaylistView

data class SoundeoConfigRequest(
    val sourcePlaylistId: String,
    val inSoundeoPlaylistId: String,
    val notInSoundeoPlaylistId: String,
)

data class SoundeoPlaylistResponse(
    val id: String,
    val name: String?,
    val trackCount: Int?,
)

data class SoundeoConfigResponse(
    val configured: Boolean,
    val source: SoundeoPlaylistResponse?,
    val inSoundeo: SoundeoPlaylistResponse?,
    val notInSoundeo: SoundeoPlaylistResponse?,
)

data class SoundeoPlaylistLookupResponse(
    val id: String,
    val name: String,
    val trackCount: Int,
)

fun SoundeoConfigView.toResponse(): SoundeoConfigResponse = SoundeoConfigResponse(
    configured = configured,
    source = source?.toResponse(),
    inSoundeo = inSoundeo?.toResponse(),
    notInSoundeo = notInSoundeo?.toResponse(),
)

fun PlaylistRef.toLookupResponse(): SoundeoPlaylistLookupResponse =
    SoundeoPlaylistLookupResponse(
        id = id,
        name = name,
        trackCount = trackCount,
    )

private fun SoundeoPlaylistView.toResponse(): SoundeoPlaylistResponse =
    SoundeoPlaylistResponse(
        id = id,
        name = name,
        trackCount = trackCount,
    )
