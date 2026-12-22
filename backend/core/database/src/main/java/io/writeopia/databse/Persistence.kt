package io.writeopia.databse

import io.writeopia.sql.WriteopiaDbBackend

private val debugModeFromEnv: Boolean
    get() = System.getenv("WRITEOPIA_DEBUG_MODE")?.toBoolean() ?: false

/**
 * The database of a service. In debug mode it is an embedded Postgres with the schema created;
 * otherwise the Postgres the environment points to.
 */
fun configurePersistence(debugMode: Boolean = debugModeFromEnv): WriteopiaDbBackend {
    val driver = HikariCp.driver(debugMode)
    if (debugMode) {
        HikariCp.initializeSchemaIfNeeded(::createWriteopiaSchema)
    }
    return WriteopiaDbBackend(driver)
}
