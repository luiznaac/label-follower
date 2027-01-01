package com.rafaelfo.labelfollower.models

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class TrackTitleMatchingTest : StringSpec({

    "normalizes case, punctuation, diacritics and feat credits" {
        val cases = mapOf(
            "Beyoncé – Déjà Vu!" to "beyonce deja vu",
            "Don't Stop" to "don t stop",
            "One Night feat. Guest" to "one night",
            "One Night FEAT Guest" to "one night",
            "One Night ft. Guest" to "one night",
            "One Night featuring Guest" to "one night",
            "  Technogen   -   One Night  " to "technogen one night",
            "Ørjan Łódź" to "ørjan łodz",
        )

        for ((raw, expected) in cases) {
            TrackTitleMatching.normalize(raw) shouldBe expected
        }
    }

    "strips every parenthetical or bracket version suffix to get the base title" {
        val cases = mapOf(
            "One Night (Extended Mix)" to "One Night",
            "One Night (Original Mix)" to "One Night",
            "One Night (Radio Edit)" to "One Night",
            "One Night (Live)" to "One Night",
            "One Night (Acoustic)" to "One Night",
            "One Night (Cover)" to "One Night",
            "One Night (Instrumental)" to "One Night",
            "One Night (Some Artist Remix)" to "One Night",
            "One Night [Extended Mix]" to "One Night",
            "One Night (Extended Mix) [Club]" to "One Night",
        )

        for ((raw, expected) in cases) {
            TrackTitleMatching.baseTitle(raw) shouldBe expected
        }
    }

    "splits a Soundeo row into artist line and title" {
        TrackTitleMatching.splitRowText("Technogen, Guest - One Night (Extended Mix)") shouldBe
            TrackRowText(artistLine = "Technogen, Guest", title = "One Night (Extended Mix)")
        TrackTitleMatching.splitRowText("No separator here") shouldBe null
    }

    "parses Soundeo's artist line into comma-separated artists" {
        TrackTitleMatching.parseArtists("Technogen, Guest,  Guest ") shouldBe listOf("technogen", "guest")
    }

    "matches on equal normalized base title and at least one shared normalized artist" {
        val cases = listOf(
            Triple(
                "Déjà Vu!" to listOf("Beyoncé"),
                TrackSearchRow("BEYONCE", "Deja Vu (Original Mix)", "/track/1.html"),
                true,
            ),
            Triple(
                "One Night feat. Guest" to listOf("Technogen"),
                TrackSearchRow("Technogen", "One Night (Extended Mix)", "/track/2.html"),
                true,
            ),
            Triple(
                "One Night (Extended Mix)" to listOf("Technogen", "Guest"),
                TrackSearchRow("Guest, Someone Else", "One Night", "/track/3.html"),
                true,
            ),
            Triple(
                "One Night" to listOf("Technogen"),
                TrackSearchRow("Someone Else", "One Night", "/track/4.html"),
                false,
            ),
            Triple(
                "One Night" to listOf("Technogen"),
                TrackSearchRow("Technogen", "Another Night", "/track/5.html"),
                false,
            ),
        )

        for ((track, row, expected) in cases) {
            val (title, artists) = track
            TrackTitleMatching.matches(title, artists, row) shouldBe expected
        }
    }

    "takes the first matching row in Soundeo's relevance order" {
        val rows = listOf(
            TrackSearchRow("Someone Else", "One Night", "/track/1.html"),
            TrackSearchRow("Technogen", "One Night (Extended Mix)", "/track/2.html"),
            TrackSearchRow("Technogen", "One Night (Original Mix)", "/track/3.html"),
        )

        TrackTitleMatching.firstMatch("One Night", listOf("Technogen"), rows) shouldBe rows[1]
        TrackTitleMatching.firstMatch("Missing", listOf("Technogen"), rows) shouldBe null
    }
})
