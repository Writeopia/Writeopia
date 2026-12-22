package io.writeopia.api.communication

import io.ktor.server.application.Application
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.writeopia.api.core.communication.ItemSharedCommunication
import io.writeopia.api.core.communication.SignUpCommunication
import io.writeopia.api.core.email.EmailSender
import io.writeopia.api.core.server.logAtInfo
import io.writeopia.connection.logger

/**
 * The communication service: writes to people when something happens to their account
 * (the welcome email after sign-up) or is shared with them (the invitation). Started by Pub/Sub push only, it runs as a
 * GraalVM native image (Dockerfile.native) so Cloud Run can scale it to zero and still answer
 * the first push quickly.
 */
fun main() {
    logAtInfo()
    val debugMode = System.getenv("WRITEOPIA_DEBUG_MODE")?.toBoolean() ?: false
    // Without Mailgun the sender only logs each email and reports it sent: Pub/Sub would take
    // that as delivered and the email would be lost. Refusing to start keeps the events in the
    // subscription (and Cloud Run on the previous revision) until the settings are fixed.
    check(canSend(debugMode = debugMode, mailgunConfigured = EmailSender.mailgunConfigured())) {
        "MAILGUN_API_KEY and MAILGUN_DOMAIN are required (or WRITEOPIA_DEBUG_MODE=true to only log emails)"
    }
    embeddedServer(
        CIO,
        port = System.getenv("PORT")?.toIntOrNull() ?: 8080,
        host = "0.0.0.0",
        module = Application::module
    ).start(wait = true)
}

/** Only debug runs may start without Mailgun. */
internal fun canSend(debugMode: Boolean, mailgunConfigured: Boolean): Boolean = debugMode || mailgunConfigured

fun Application.module(
    signUpCommunication: SignUpCommunication = SignUpCommunication(),
    itemSharedCommunication: ItemSharedCommunication = ItemSharedCommunication(),
) {
    logger.info("Communication microservice starting")
    configureRouting(signUpCommunication, itemSharedCommunication)
}
