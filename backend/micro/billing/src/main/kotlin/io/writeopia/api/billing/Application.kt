package io.writeopia.api.billing

import io.ktor.server.application.Application
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.writeopia.api.core.auth.utils.installAuth
import io.writeopia.api.core.billing.Billing
import io.writeopia.api.core.billing.BillingConfig
import io.writeopia.api.core.billing.BillingService
import io.writeopia.api.core.billing.googleplay.GooglePlayApiGateway
import io.writeopia.api.core.billing.googleplay.GooglePlayBilling
import io.writeopia.api.core.billing.googleplay.model.GooglePlayConfig
import io.writeopia.api.core.billing.stripe.StripeApiGateway
import io.writeopia.api.core.billing.stripe.StripeWebhook
import io.writeopia.api.core.server.configureSerialization
import io.writeopia.connection.logger
import io.writeopia.databse.configurePersistence
import io.writeopia.pubsub.AccountDeletionEventPayload
import io.writeopia.pubsub.AccountDeletionTopics
import io.writeopia.pubsub.PubsubPublisher
import kotlinx.serialization.json.Json

fun main() {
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
    debugMode: Boolean = System.getenv("WRITEOPIA_DEBUG_MODE")?.toBoolean() ?: false,
    billing: Billing? = createBilling(debugMode),
) {
    logger.info("Billing microservice starting - debug: $debugMode, configured: ${billing != null}")
    installAuth()
    configureSerialization()
    configureRouting(billing, debugMode)
}

/**
 * Billing from the environment. Without the Stripe configuration the service does not start,
 * except in debug mode, where its routes answer 503.
 */
private fun createBilling(debugMode: Boolean): Billing? {
    val config = try {
        BillingConfig.fromEnv()
    } catch (e: IllegalStateException) {
        if (!debugMode) throw e
        logger.warn("${e.message}: the billing routes answer 503")
        return null
    }

    val db = configurePersistence(debugMode)
    val googlePlay = GooglePlayConfig.fromEnv()

    return Billing(
        service = BillingService(db, StripeApiGateway(config)),
        googlePlay = GooglePlayBilling(db, GooglePlayApiGateway(googlePlay), googlePlay.productIds),
        googlePlayPackageName = googlePlay.packageName,
        webhook = StripeWebhook(config.webhookSecret),
        subscriptionCancelled = { userId ->
            PubsubPublisher.publish(
                topicId = AccountDeletionTopics.BILLING_COMPLETED,
                orderingKey = userId,
                payload = Json.encodeToString(
                    AccountDeletionEventPayload.serializer(),
                    AccountDeletionEventPayload(userId = userId),
                ),
                debugMode = debugMode,
            )
        },
    )
}
