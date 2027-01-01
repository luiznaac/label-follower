package com.rafaelfo.labelfollower.models

import java.text.Normalizer
import java.util.Locale

// The fixed canonicalization rule from ADR 0002: Unicode NFKC, trim, collapse internal
// whitespace, locale-invariant lowercase. No legal-suffix or year stripping — labels appear
// with those tokens in Spotify data and removing them collides distinct names.
object LabelCanonicalization {

    private val WHITESPACE = Regex("""\s+""")
    private val OWNER_PREFIX = Regex("""^\s*(?:[℗©]|\([PpCc]\))?\s*(?:\d{4}(?=\s|$))?\s*""")

    fun canonicalKey(raw: String): String =
        Normalizer.normalize(raw, Normalizer.Form.NFKC)
            .trim()
            .replace(WHITESPACE, " ")
            .lowercase(Locale.ROOT)

    fun ownerKey(raw: String): String = canonicalKey(OWNER_PREFIX.replaceFirst(raw, ""))
}
