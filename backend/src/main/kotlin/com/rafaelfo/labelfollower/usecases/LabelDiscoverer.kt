package com.rafaelfo.labelfollower.usecases

import com.rafaelfo.labelfollower.models.Album
import com.rafaelfo.labelfollower.models.CandidateEvidence
import com.rafaelfo.labelfollower.models.CandidateTriggerSource
import com.rafaelfo.labelfollower.models.CatalogInterval
import com.rafaelfo.labelfollower.models.Label
import com.rafaelfo.labelfollower.models.LabelCandidate
import com.rafaelfo.labelfollower.models.LabelMembership
import org.springframework.stereotype.Service
import java.time.Clock

data class LabelDiscovery(
    val acceptedAlbums: Set<Album>,
    val candidates: List<LabelCandidate>,
)

@Service
class LabelDiscoverer(
    private val externalInfoGateway: ExternalInfoGateway,
    private val ourInfoGateway: OurInfoGateway,
    private val catalogWindow: CatalogWindow,
    private val clock: Clock,
) {

    fun catalogFrom(label: Label): Set<Album> =
        admittedAlbums(label, surfacedAlbums(label, catalogWindow.interval(clock)))

    fun discover(label: Label): LabelDiscovery {
        val surfaced = surfacedAlbums(label, catalogWindow.interval(clock))
        val acceptedAlbums = admittedAlbums(label, surfaced)
        val candidates = surfaced
            .groupBy { it.album.albumId }
            .mapNotNull { (albumId, entries) -> candidateEvidence(label, albumId, entries) }
            .map { evidence -> ourInfoGateway.recordCandidate(label, evidence) }
        return LabelDiscovery(acceptedAlbums = acceptedAlbums, candidates = candidates)
    }

    private fun admittedAlbums(label: Label, surfaced: List<SurfacedRelease>): Set<Album> =
        surfaced
            .map { it.album }
            .distinctBy { it.albumId }
            .filter { label.admits(it.reportedLabel) }
            .toSet()

    private fun surfacedAlbums(label: Label, interval: CatalogInterval): List<SurfacedRelease> =
        externalInfoGateway.searchAlbums(label, interval)
            .map { SurfacedRelease(it, CandidateTriggerSource.SEARCH) } +
            externalInfoGateway.getAlbumsByArtists(label.artistIds, interval)
                .map { SurfacedRelease(it, CandidateTriggerSource.ARTIST) }

    private fun candidateEvidence(
        label: Label,
        albumId: String,
        entries: List<SurfacedRelease>,
    ): CandidateEvidence? {
        val album = entries.first().album
        return when (label.membershipOf(album.reportedLabel, album.ownerKeys)) {
            LabelMembership.Admitted -> null
            is LabelMembership.Candidate ->
                evidence(albumId, album, CandidateTriggerSource.OWNER)
            LabelMembership.Unmatched ->
                entries
                    .firstOrNull { it.triggerSource == CandidateTriggerSource.ARTIST }
                    ?.let { evidence(albumId, it.album, it.triggerSource) }
                    ?: evidence(albumId, album, CandidateTriggerSource.SEARCH)
        }
    }

    private fun evidence(
        albumId: String,
        album: Album,
        triggerSource: CandidateTriggerSource,
    ): CandidateEvidence {
        val anchor = album.tracks.minByOrNull { it.spotifyId }
        return CandidateEvidence(
            spotifyAlbumId = albumId,
            spotifyTrackId = anchor?.spotifyId,
            albumName = album.name,
            artists = album.artistNames.joinToString(", "),
            releaseDate = album.releaseDate.raw,
            trackName = anchor?.name,
            reportedLabel = album.reportedLabel,
            ownerKeys = album.ownerKeys,
            triggerSource = triggerSource,
        )
    }
}

private data class SurfacedRelease(
    val album: Album,
    val triggerSource: CandidateTriggerSource,
)
