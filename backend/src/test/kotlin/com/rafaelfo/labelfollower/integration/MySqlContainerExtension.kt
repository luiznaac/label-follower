package com.rafaelfo.labelfollower.integration

import com.rafaelfo.labelfollower.config.DATABASE_NAME
import com.rafaelfo.labelfollower.config.migration.migrate
import io.kotest.core.extensions.Extension
import io.kotest.core.listeners.AfterProjectListener
import io.kotest.core.listeners.AfterTestListener
import io.kotest.core.listeners.BeforeProjectListener
import io.kotest.core.test.TestCase
import io.kotest.engine.test.TestResult
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.testcontainers.containers.MySQLContainer
import java.net.ServerSocket

// One MySQL container and one app port per test JVM, so two concurrent suite runs never contend for
// a host port. The container is started before any spec and the coordinates it exposes are published
// as system properties — which outrank application.properties — so DatabaseConfig and Spring's
// server follow the harness without a code change.
object MySqlContainerExtension : Extension, BeforeProjectListener, AfterProjectListener, AfterTestListener {

    override suspend fun beforeProject() {
        TestMySql.start()
        publishCoordinates()
        // The container starts empty — db/migration/V*.sql is applied by Flyway, not by an init
        // script — so migrate it to head once per JVM before any spec boots the Spring context.
        migrate(
            host = TestMySql.host,
            port = TestMySql.mappedPort.toString(),
            user = TestMySql.username,
            password = TestMySql.password,
        )
    }

    override suspend fun afterProject() {
        TestMySql.stop()
    }

    override suspend fun afterTest(testCase: TestCase, result: TestResult) {
        if (testCase.spec::class.annotations.none { it.annotationClass == IntegrationTest::class }) {
            return
        }
        withContext(Dispatchers.IO) {
            val database = TestMySql.databaseName
            val truncation = TestMySql.execInContainer(
                "bash",
                "-c",
                """
                    mysql -uroot -Nse 'show tables' $database | while read table; do
                       if [ "${'$'}table" != 'flyway_schema_history' ]; then
                           mysql -uroot -e "set FOREIGN_KEY_CHECKS=0; truncate table \`${'$'}table\`" $database;
                       fi
                    done
                """.trimIndent(),
            )
            truncation.exitCode shouldBe 0
        }
    }

    private fun publishCoordinates() {
        System.setProperty("mysql.host", TestMySql.host)
        System.setProperty("mysql.port", TestMySql.mappedPort.toString())
        System.setProperty("mysql.user", TestMySql.username)
        System.setProperty("mysql.password", TestMySql.password)
        System.setProperty("server.port", freePort().toString())
    }
}

// Mirrors backend/docker-compose.yml's database so the suite runs against the same MySQL schema
// the dev stack and the image do.
internal class MySqlTestContainer : MySQLContainer<MySqlTestContainer>("mysql:9.4.0") {
    init {
        withDatabaseName(DATABASE_NAME)
        withUsername("root")
        withPassword("")
        // See src/test/resources/mysql-test-conf/my.cnf.
        withConfigurationOverride("mysql-test-conf")
    }
}

internal val TestMySql = MySqlTestContainer()

internal val MySqlTestContainer.mappedPort: Int
    get() = getMappedPort(MySQLContainer.MYSQL_PORT)

// Probe-then-rebind has a millisecond-wide TOCTOU window; Testcontainers itself relies on
// OS-assigned ports the same way. The OS ephemeral range is disjoint from the dev block range.
private fun freePort() = ServerSocket(0).use { it.localPort }
