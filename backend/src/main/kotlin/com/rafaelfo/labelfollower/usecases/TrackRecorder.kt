package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Album
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.Track
import org.springframework.stereotype.Service

// The single recording write path: owns all write-path persistence for a label's discovered
// releases. Resolution and signature growth happen inside one unit-of-work transaction so a
// recording failure rolls the whole write back.
@Service
class TrackRecorder(
    private val ourInfoGateway: OurInfoGateway,
    private val trackRecordingGateway: TrackRecordingGateway,
    private val unitOfWork: UnitOfWork,
) {

    fun record(label: Label, albums: Set<Album>, tracks: Set<Track> = emptySet()) {
        unitOfWork.inTransaction {
            val resolved = resolvedLabel(label)
            trackRecordingGateway.recordLabel(resolved)
            for (album in albums) {
                trackRecordingGateway.recordAlbum(resolved.canonicalName, album)
            }
            if (tracks.isNotEmpty()) {
                trackRecordingGateway.recordTracks(resolved.canonicalName, tracks)
            }
        }
    }

    private fun resolvedLabel(label: Label): Label {
        val stored = ourInfoGateway.getLabelBy(label.canonicalName) ?: return label
        return stored.copy(
            aliases = stored.aliases + label.aliases,
            ownerKeys = stored.ownerKeys + label.ownerKeys,
            artistIds = stored.artistIds + label.artistIds,
            copyrights = stored.copyrights + label.copyrights,
        )
    }
}
