package com.rafaelfo.labelfollower.models

import com.rafaelfo.labelfollower.usecases.error.InvalidArgumentException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class PlaylistIdTest : StringSpec({

    "accepts a 22-character alphanumeric playlist id" {
        PlaylistId.parse("4pX2kL9sQe7mN1vT8wYb3C").value shouldBe "4pX2kL9sQe7mN1vT8wYb3C"
    }

    "trims surrounding whitespace before validating" {
        PlaylistId.parse("  4pX2kL9sQe7mN1vT8wYb3C  ").value shouldBe "4pX2kL9sQe7mN1vT8wYb3C"
    }

    "rejects malformed input and carries the field when supplied" {
        for (raw in listOf("", "   ", "short", "https://open.spotify.com/playlist/4pX2kL9sQe7mN1vT8wYb3C")) {
            val failure = shouldThrow<InvalidArgumentException> {
                PlaylistId.parse(raw, field = "sourcePlaylistId")
            }
            failure.field shouldBe "sourcePlaylistId"
        }
    }

    "rejects an id that is not exactly 22 alphanumeric characters" {
        shouldThrow<InvalidArgumentException> { PlaylistId.parse("4pX2kL9sQe7mN1vT8wYb3") }
        shouldThrow<InvalidArgumentException> { PlaylistId.parse("4pX2kL9sQe7mN1vT8wYb3C!") }
    }
})
