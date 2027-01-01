package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Isrc
import com.rafaelfo.labelfollower.models.Track
import com.rafaelfo.labelfollower.usecases.error.ResourceNotFoundException
import org.springframework.stereotype.Service

@Service
class TrackFinder(
    private val trackGateway: ExternalInfoGateway,
) {

    fun findBy(isrc: String): Track =
        trackGateway.findTrackBy(isrc) ?: throw ResourceNotFoundException()

    fun findBy(isrc: Isrc): Track = findBy(isrc.value)
}
