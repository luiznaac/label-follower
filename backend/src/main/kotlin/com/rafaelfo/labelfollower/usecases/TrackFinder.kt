package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Isrc
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.models.TrackLookup
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import org.springframework.stereotype.Service

@Service
class TrackFinder(
    private val trackGateway: ExternalInfoGateway,
) {

    fun findBy(isrc: String): Track = findWithLabelBy(isrc).track

    fun findBy(isrc: Isrc): Track = findBy(isrc.value)

    fun findWithLabelBy(isrc: String): TrackLookup =
        trackGateway.findTrackBy(isrc) ?: throw ResourceNotFoundException()

    fun findWithLabelBy(isrc: Isrc): TrackLookup = findWithLabelBy(isrc.value)
}
