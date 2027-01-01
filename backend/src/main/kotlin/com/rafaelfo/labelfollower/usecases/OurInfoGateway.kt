package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Label

// Read-only view of our own persisted label/track data. Every method is side-effect free; all
// writes (label/copyright creation, upserts and links) live on the TrackRecorder write path.
interface OurInfoGateway {

    fun knownTrackIsrcs(canonicalKey: String): Set<String>

    fun getLabelBy(labelName: String): Label?

    fun getLabels(): Set<Label>
}
