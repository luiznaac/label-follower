package com.rafaelfo.labelfollower.models

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import java.util.Locale

class LabelCanonicalizationTest : StringSpec({

    "canonical key applies NFKC, trim, collapses whitespace and lowercases" {
        LabelCanonicalization.canonicalKey("  Monstercat\t  Music  ") shouldBe "monstercat music"
        LabelCanonicalization.canonicalKey("ＬＡＢＥＬ　ＯＮＥ") shouldBe "label one"
        LabelCanonicalization.canonicalKey("ﬁnest Records") shouldBe "finest records"
    }

    "canonical key lowercases locale-invariantly" {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr"))
            LabelCanonicalization.canonicalKey("ISLAND") shouldBe "island"
            LabelCanonicalization.canonicalKey("Label I") shouldBe "label i"
        } finally {
            Locale.setDefault(previous)
        }
    }

    "canonical key keeps legal suffixes and years" {
        LabelCanonicalization.canonicalKey("2021 Hospital Records") shouldBe "2021 hospital records"
        LabelCanonicalization.canonicalKey("Ninja Recordings") shouldBe "ninja recordings"
    }

    "owner key strips the leading marker and four-digit year before normalizing" {
        LabelCanonicalization.ownerKey("℗ 2026 Monstercat") shouldBe "monstercat"
        LabelCanonicalization.ownerKey("(P) 2026 Foo Music") shouldBe "foo music"
        LabelCanonicalization.ownerKey("© 2026 Bar Music") shouldBe "bar music"
        LabelCanonicalization.ownerKey("(C) 2026 Baz") shouldBe "baz"
        LabelCanonicalization.ownerKey("2026 No Marker") shouldBe "no marker"
        LabelCanonicalization.ownerKey("℗ Monstercat") shouldBe "monstercat"
        LabelCanonicalization.ownerKey("  MONSTERCAT  ") shouldBe "monstercat"
    }

    "owner key keeps years and suffixes that are not leading" {
        LabelCanonicalization.ownerKey("℗ 2026 Records 2025") shouldBe "records 2025"
    }
})
