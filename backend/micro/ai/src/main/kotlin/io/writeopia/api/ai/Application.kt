package io.writeopia.api.ai

import io.writeopia.api.core.server.logAtInfo
import io.ktor.server.application.Application
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.writeopia.api.core.server.configureSerialization
import io.writeopia.api.core.server.installCORS
import io.writeopia.connection.logger
import io.writeopia.databse.configurePersistence
import io.writeopia.sql.WriteopiaDbBackend

fun main() {
    logAtInfo()
    embeddedServer(
        CIO,
        port = 8080,
        host = "0.0.0.0",
        module = Application::module
    ).start(wait = true)
}

fun Application.module(
    debugMode: Boolean = System.getenv("WRITEOPIA_DEBUG_MODE")?.toBoolean() ?: false,
    writeopiaDb: WriteopiaDbBackend? = configurePersistence()
) {
    logger.info("AI microservice starting - debug: $debugMode")
    installCORS()
    installAuth()
    configureRouting(debugMode = debugMode, writeopiaDb = writeopiaDb)
    configureSerialization()
}
