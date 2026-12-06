package io.writeopia.api.billing

import io.writeopia.databse.HikariCp
import io.writeopia.databse.createWriteopiaSchema
import io.writeopia.sql.WriteopiaDbBackend

fun configurePersistence(debugMode: Boolean): WriteopiaDbBackend {
    val driver = HikariCp.driver(debugMode)
    if (debugMode) {
        HikariCp.initializeSchemaIfNeeded(::createWriteopiaSchema)
    }
    return WriteopiaDbBackend(driver)
}
