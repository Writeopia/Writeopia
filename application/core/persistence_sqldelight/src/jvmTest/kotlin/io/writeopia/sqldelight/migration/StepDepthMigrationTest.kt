package io.writeopia.sqldelight.migration

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** Migration 25 adds the depth of the steps; the steps already saved get no shift. */
class StepDepthMigrationTest {

    private val migration = File("src/commonMain/sqldelight/migration/25.sqm").readText()

    @Test
    fun `existing steps get depth 0 and new ones keep theirs`() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(
            null,
            """
            CREATE TABLE storyStepEntity (
              id TEXT PRIMARY KEY, local_id TEXT NOT NULL, type INTEGER NOT NULL, parent_id TEXT, url TEXT,
              path TEXT, text TEXT, checked INTEGER NOT NULL, position TEXT NOT NULL, document_id TEXT NOT NULL,
              is_group INTEGER NOT NULL, has_inner_steps INTEGER NOT NULL, background_color INTEGER,
              tags TEXT NOT NULL, spans TEXT NOT NULL, link_to_document TEXT, last_updated_at INTEGER
            )
            """.trimIndent(),
            0
        )
        driver.execute(
            null,
            "INSERT INTO storyStepEntity VALUES ('old', 'old', 0, NULL, NULL, NULL, 'a', 0, '0001000000', 'd1', 0, 0, NULL, '', '', NULL, 1)",
            0
        )

        migration.lines().filterNot { it.trimStart().startsWith("--") }.joinToString("\n")
            .split(";").map(String::trim).filter(String::isNotEmpty)
            .forEach { statement -> driver.execute(null, statement, 0) }

        driver.execute(
            null,
            "INSERT INTO storyStepEntity VALUES ('new', 'new', 0, NULL, NULL, NULL, 'b', 0, '0002000000', 'd1', 0, 0, NULL, '', '', NULL, 1, 2)",
            0
        )

        assertEquals(listOf("old" to 0L, "new" to 2L), depths(driver))
    }

    private fun depths(driver: JdbcSqliteDriver): List<Pair<String, Long>> =
        driver.executeQuery(
            null,
            "SELECT id, depth FROM storyStepEntity ORDER BY position",
            { cursor ->
                val rows = mutableListOf<Pair<String, Long>>()
                while (cursor.next().value) rows.add(cursor.getString(0)!! to cursor.getLong(1)!!)
                QueryResult.Value(rows.toList())
            },
            0
        ).value
}
