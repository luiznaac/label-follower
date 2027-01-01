package com.rafaelfo.labelfollower.config.migration

import com.rafaelfo.labelfollower.config.mysqlJdbcUrl
import com.rafaelfo.labelfollower.integration.TestMySql
import com.rafaelfo.labelfollower.integration.mappedPort
import com.rafaelfo.labelfollower.integrations.database.allTables
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import org.jetbrains.exposed.v1.core.ExperimentalDatabaseMigrationApi
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.migration.jdbc.MigrationUtils

// The guard that keeps db/migration/ and the Exposed tables from drifting apart — the failure
// mode that made `mysql/init.sql` unmaintainable. MySqlContainerExtension.beforeProject() already
// migrated this database to head before any spec runs; this asks Exposed what would still have
// to change for it to match `allTables`. Anything non-empty means someone edited a *Table without
// writing the migration, or vice versa. The mapped port is the one this run's container exposes.
//
// Needs a Docker daemon: `./gradlew unitTest` excludes it and never touches Docker, while the
// Docker-backed lanes run it after `dockerPreflight` has confirmed the daemon is reachable.
//
// Kotest filters on its own `@Tags`; it ignores the JUnit `@Tag` and the platform `excludeTags`
// filter, so the exclusion rides on Kotest's tag expression (`kotest.tags`).
@Tags("integration")
@OptIn(ExperimentalDatabaseMigrationApi::class)
class MigrationSchemaTest : StringSpec({

    "migrations produce exactly the schema the Exposed tables declare" {
        val db = Database.connect(
            url = mysqlJdbcUrl(host = TestMySql.host, port = TestMySql.mappedPort.toString()),
            driver = "com.mysql.cj.jdbc.Driver",
            user = TestMySql.username,
            password = TestMySql.password,
        )
        transaction(db) {
            MigrationUtils.statementsRequiredForDatabaseMigration(*allTables).shouldBeEmpty()
        }
    }
})
