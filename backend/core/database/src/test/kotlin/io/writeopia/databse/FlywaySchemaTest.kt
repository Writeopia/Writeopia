package io.writeopia.databse

import app.cash.sqldelight.driver.jdbc.asJdbcDriver
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import org.flywaydb.core.Flyway
import java.io.File
import javax.sql.DataSource
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The Flyway migrations (`backend/db/migrations`, run on production by the
 * `writeopia-db-migrate` job) must build the same schema as the one the services create in
 * debug mode and tests (`createWriteopiaSchema`: the SQLDelight `.sq` files plus the tables
 * outside them). A `.sq` change without its V file, or the reverse, fails here.
 *
 * Compared: the columns (type, nullability, default), the constraints and the indexes of the
 * public schema, Flyway's own history table left out.
 */
class FlywaySchemaTest {

    private val postgres: EmbeddedPostgres = EmbeddedPostgres.start()

    @AfterTest
    fun tearDown() {
        postgres.close()
    }

    @Test
    fun `flyway migrations build the same schema as createWriteopiaSchema`() {
        val fromSqlDelight = newDatabase("from_sqldelight")
        val fromFlyway = newDatabase("from_flyway")

        createWriteopiaSchema(fromSqlDelight.asJdbcDriver())
        val result = Flyway.configure()
            .dataSource(fromFlyway)
            .locations("filesystem:${migrationsDir().absolutePath}")
            .load()
            .migrate()
        assertTrue(result.success, "Flyway migrate failed")

        val expected = describe(fromSqlDelight)
        val actual = describe(fromFlyway)

        assertTrue(expected.isNotEmpty(), "createWriteopiaSchema created nothing")
        val missing = expected - actual
        val extra = actual - expected
        if (missing.isNotEmpty() || extra.isNotEmpty()) {
            fail(
                buildString {
                    appendLine("The Flyway migrations and createWriteopiaSchema disagree.")
                    if (missing.isNotEmpty()) {
                        appendLine("Only in createWriteopiaSchema (add a V file):")
                        missing.sorted().forEach { appendLine("  $it") }
                    }
                    if (extra.isNotEmpty()) {
                        appendLine("Only in the Flyway migrations (add it to the .sq files):")
                        extra.sorted().forEach { appendLine("  $it") }
                    }
                }
            )
        }
    }

    @Test
    fun `migration file names follow the Flyway convention`() {
        val pattern = Regex("""V\d+(_\d+)*__[a-z0-9_]+\.sql""")
        val files = migrationsDir().listFiles().orEmpty().map { it.name }.filter { it.endsWith(".sql") }
        assertTrue(files.isNotEmpty(), "No migrations in ${migrationsDir()}")
        val wrong = files.filterNot(pattern::matches)
        assertEquals(emptyList(), wrong, "Name migrations V<version>__<snake_case>.sql")
    }

    private fun newDatabase(name: String): DataSource {
        postgres.postgresDatabase.connection.use { connection ->
            connection.createStatement().use { it.execute("CREATE DATABASE $name") }
        }
        return postgres.getDatabase("postgres", name)
    }

    private fun migrationsDir(): File {
        val path = System.getProperty("writeopia.flyway.migrations")
            ?: error("writeopia.flyway.migrations is not set (see backend/core/database/build.gradle.kts)")
        return File(path).also { require(it.isDirectory) { "$it is not a directory" } }
    }

    private fun describe(dataSource: DataSource): Set<String> =
        dataSource.connection.use { connection ->
            val rows = mutableSetOf<String>()
            fun collect(sql: String) {
                connection.createStatement().use { statement ->
                    statement.executeQuery(sql).use { result ->
                        val count = result.metaData.columnCount
                        while (result.next()) {
                            rows += (1..count).joinToString(" | ") { result.getString(it) ?: "null" }
                        }
                    }
                }
            }
            collect(
                """
                SELECT 'column', table_name, column_name, data_type, is_nullable, column_default
                FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name <> 'flyway_schema_history'
                """.trimIndent()
            )
            collect(
                """
                SELECT 'constraint', rel.relname, con.contype, pg_get_constraintdef(con.oid)
                FROM pg_constraint con
                JOIN pg_class rel ON rel.oid = con.conrelid
                JOIN pg_namespace ns ON ns.oid = rel.relnamespace
                WHERE ns.nspname = 'public' AND rel.relname <> 'flyway_schema_history'
                """.trimIndent()
            )
            collect(
                """
                SELECT 'index', tablename, indexdef
                FROM pg_indexes
                WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history'
                """.trimIndent()
            )
            rows
        }
}
