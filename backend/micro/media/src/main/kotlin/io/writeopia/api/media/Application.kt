package io.writeopia.api.media

import io.writeopia.api.core.server.logAtInfo
import io.ktor.server.application.Application
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.writeopia.api.core.auth.utils.installAuth
import io.writeopia.api.core.server.configureSerialization
import io.writeopia.api.core.server.installCORS
import io.writeopia.connection.logger

fun main() {
    logAtInfo()
    // Cloud Run injects PORT env var
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080

    embeddedServer(
        CIO,
        port = port,
        host = "0.0.0.0",
        module = Application::module
    ).start(wait = true)
}

fun Application.module(
    debugMode: Boolean = System.getenv("WRITEOPIA_DEBUG_MODE")?.toBoolean() ?: false
) {
    logger.info("Media microservice starting - debug: $debugMode")
    installCORS()
    installAuth()
    configureRouting(debugMode)
    configureSerialization()
}
