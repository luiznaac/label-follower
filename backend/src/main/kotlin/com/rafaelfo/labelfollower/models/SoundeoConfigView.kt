package com.rafaelfo.labelfollower.models

data class SoundeoConfigView(
    val configured: Boolean,
    val source: SoundeoPlaylistRef?,
    val inSoundeo: SoundeoPlaylistRef?,
    val notInSoundeo: SoundeoPlaylistRef?,
) {

    companion object {
        fun unconfigured() = SoundeoConfigView(
            configured = false,
            source = null,
            inSoundeo = null,
            notInSoundeo = null,
        )

        fun configured(
            source: SoundeoPlaylistRef,
            inSoundeo: SoundeoPlaylistRef,
            notInSoundeo: SoundeoPlaylistRef,
        ) = SoundeoConfigView(
            configured = true,
            source = source,
            inSoundeo = inSoundeo,
            notInSoundeo = notInSoundeo,
        )
    }
}
