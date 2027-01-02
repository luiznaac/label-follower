package com.rafaelfo.labelfollower.config.migration

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import java.io.File

class MigrationFilesTest : StringSpec({

    val v1 = File(MIGRATIONS_DIRECTORY, "V1__init.sql")
    val v2 = File(MIGRATIONS_DIRECTORY, "V2__soundeo_config.sql")
    val v3 = File(MIGRATIONS_DIRECTORY, "V3__add_label_playlist.sql")
    val v4 = File(MIGRATIONS_DIRECTORY, "V4__soundeo_run.sql")

    "db/migration holds the init, soundeo config, label playlist and soundeo run migrations" {
        File(MIGRATIONS_DIRECTORY).listFiles().orEmpty().map { it.name }.sorted() shouldContainExactly listOf(
            v1.name,
            v2.name,
            v3.name,
            v4.name,
        )
    }

    "V1 carries no version-era timestamp-default comment" {
        val commentedTimestampRationale = v1.readLines()
            .filter { it.trimStart().startsWith("--") }
            .any { it.contains("no DEFAULT", ignoreCase = true) }

        commentedTimestampRationale shouldBe false
    }
})
