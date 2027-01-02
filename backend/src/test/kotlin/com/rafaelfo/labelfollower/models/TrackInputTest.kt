package com.rafaelfo.labelfollower.models

import com.rafaelfo.labelfollower.usecases.error.InvalidArgumentException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class TrackInputTest : StringSpec({

    "parses an ISRC with the existing normalization rule" {
        val canonical = Isrc.parse("USRC11700001")
        val cases = listOf(
            "USRC11700001",
            "  us-rc1-17-00001  ",
            "ISRC US-RC1-17-00001",
        )

        for (raw in cases) {
            TrackInput.parse(raw) shouldBe TrackInput.ByIsrc(canonical)
        }
    }

    "parses a Spotify track link or URI" {
        val id = "4uLU6hMCjMI75M1A2tKUQC"
        val cases = listOf(
            "spotify:track:$id",
            "https://open.spotify.com/track/$id",
            "https://open.spotify.com/track/$id?si=abc123",
            "https://open.spotify.com/intl-pt/track/$id",
            "https://open.spotify.com/intl-pt/track/$id?si=abc123&utm_source=copy-link",
            "https://open.spotify.com/pt-BR/track/$id",
            "  https://open.spotify.com/track/$id  ",
            "spotify:track:trk-ncs-1",
            "https://open.spotify.com/track/trk-ncs-1",
        )

        for (raw in cases) {
            val expected = if (raw.contains("trk-ncs-1")) "trk-ncs-1" else id
            TrackInput.parse(raw) shouldBe TrackInput.BySpotifyId(expected)
        }
    }

    "rejects malformed input with a bounded invalid argument" {
        val invalid = listOf(
            "",
            "   ",
            "not-a-track",
            "spotify:track:",
            "spotify:track:bad id",
            "spotify:album:4uLU6hMCjMI75M1A2tKUQC",
            "https://open.spotify.com/album/4uLU6hMCjMI75M1A2tKUQC",
            "https://open.spotify.com/track/",
            "https://open.spotify.com/track/bad/id",
            "https://open.spotify.com/intl-pt/album/4uLU6hMCjMI75M1A2tKUQC",
            "https://example.com/track/4uLU6hMCjMI75M1A2tKUQC",
            "open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC",
        )

        for (raw in invalid) {
            shouldThrow<InvalidArgumentException> { TrackInput.parse(raw) }
        }
    }
})
