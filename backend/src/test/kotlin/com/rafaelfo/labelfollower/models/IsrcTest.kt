package com.rafaelfo.labelfollower.models

import com.rafaelfo.labelfollower.usecases.error.InvalidArgumentException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class IsrcTest : StringSpec({

    "normalizes trimmed, prefixed, separated and lower-case forms" {
        val expected = "USRC11700001"

        Isrc.parse("  US-RC1-17-00001  ").value shouldBe expected
        Isrc.parse("US RC1 17 00001").value shouldBe expected
        Isrc.parse("us-rc1-17-00001").value shouldBe expected
        Isrc.parse("ISRC US-RC1-17-00001").value shouldBe expected
        Isrc.parse("ISRC: US-RC1-17-00001").value shouldBe expected
        Isrc.parse("ISRC-US-RC1-17-00001").value shouldBe expected
        Isrc.parse("isrc:us-rc1-17-00001").value shouldBe expected
    }

    "keeps an already canonical value unchanged" {
        Isrc.parse("USRC11700001").value shouldBe "USRC11700001"
    }

    "rejects invalid structure" {
        val invalid = listOf(
            "",
            "USRC1170000",
            "USRC117000011",
            "U1RC11700001",
            "USRC1170000A",
            "não é um isrc",
            "ISRCUSRC11700001",
        )

        for (raw in invalid) {
            shouldThrow<InvalidArgumentException> { Isrc.parse(raw) }
        }
    }
})
