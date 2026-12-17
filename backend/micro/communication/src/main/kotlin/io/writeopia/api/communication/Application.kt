package io.writeopia.api.communication

import io.ktor.server.application.Application
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.writeopia.api.core.communication.SignUpCommunication
import io.writeopia.api.core.server.logAtInfo
import io.writeopia.connection.logger

/**
 * The communication service: writes to people when something happens to their account
 * (for now, the welcome email after sign-up). Started by Pub/Sub push only, it runs as a
 * GraalVM native image (Dockerfile.native) so Cloud Run can scale it to zero and still answer
 * the first push quickly.
 */
fun main() {
    logAtInfo()
    embeddedServer(
        CIO,
        port = System.getenv("PORT")?.toIntOrNull() ?: 8080,
        host = "0.0.0.0",
        module = Application::module
    ).start(wait = true)
}

fun Application.module(signUpCommunication: SignUpCommunication = SignUpCommunication()) {
    logger.info("Communication microservice starting")
    configureRouting(signUpCommunication)
}
