package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Album
import com.rafaelfo.labelfollower.models.Label

// The write-side persistence port behind TrackRecorder — the only path that creates or grows a
// label signature, upserts tracks and albums, and links them. Reads never write.
interface TrackRecordingGateway {

    fun recordLabel(label: Label)

    fun recordAlbum(canonicalKey: String, album: Album)
}
