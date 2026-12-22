package io.writeopia.api.core.billing.googleplay

import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import io.writeopia.api.core.billing.googleplay.dto.GoogleApiErrorResponse
import io.writeopia.api.core.billing.googleplay.dto.SubscriptionPurchaseV2
import io.writeopia.api.core.billing.googleplay.model.GooglePlayConfig
import io.writeopia.api.core.billing.googleplay.model.PlaySubscription
import io.writeopia.connection.UnloggedRequest
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Google answered that it doesn't know the purchase token (never issued, or long expired). */
class PlayPurchaseNotFoundException(message: String) : Exception(message)

/**
 * The few Google Play Developer API calls billing makes (`androidpublisher` v3), called as the
 * service account of the billing service: its access token comes from the metadata server of
 * Cloud Run ([MetadataAccessToken]), with the `androidpublisher` scope. That account must be
 * invited in the Play Console (Users and permissions) with "View financial data" and "Manage
 * orders and subscriptions".
 *
 * The calls are kept out of the logs of the client ([UnloggedRequest]): their urls carry the
 * purchase token, which Google asks to keep private. Each has a deadline ([DEADLINE] by default) for the whole exchange,
 * its body read; running out is an error, never a cancellation of the caller.
 */
object GooglePlayApi {

    /** The most a call to Google Play may take, its whole body read. */
    val DEADLINE: Duration = 20.seconds

    private val json = Json { ignoreUnknownKeys = true }

    private val UNKNOWN_PURCHASE_REASONS = setOf("subscriptionExpired", "productNotOwnedByUser", "invalidValue")

    /**
     * The subscription of [purchaseToken], as Google has it now (`purchases.subscriptionsv2.get`).
     * Throws [PlayPurchaseNotFoundException] when Google doesn't know the token.
     */
    suspend fun subscription(
        client: HttpClient,
        config: GooglePlayConfig,
        purchaseToken: String,
        deadline: Duration = DEADLINE,
    ): PlaySubscription {
        val (status, body) = call(deadline) {
            client.get("${applicationUrl(config)}/purchases/subscriptionsv2/tokens/${purchaseToken.encodeURLPathPart()}") {
                authorized(client)
            }
        }

        if (isUnknownPurchase(status, body)) throw PlayPurchaseNotFoundException("Google Play answered $status")
        check(status in 200..299) { "Google Play answered $status: ${body.take(300)}" }

        val purchase = json.decodeFromString(SubscriptionPurchaseV2.serializer(), body)
        return PlaySubscription(
            state = purchase.subscriptionState ?: "SUBSCRIPTION_STATE_UNSPECIFIED",
            productIds = purchase.lineItems.mapNotNull { it.productId },
            expiryTimeMs = purchase.lineItems.mapNotNull { item ->
                item.expiryTime?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            }.maxOrNull(),
            accountId = purchase.externalAccountIdentifiers?.obfuscatedExternalAccountId,
            acknowledged = purchase.acknowledgementState == "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED",
            linkedPurchaseToken = purchase.linkedPurchaseToken,
        )
    }

    /**
     * Acknowledges the purchase: Google refunds a subscription purchase not acknowledged within
     * three days.
     */
    suspend fun acknowledge(
        client: HttpClient,
        config: GooglePlayConfig,
        productId: String,
        purchaseToken: String,
        deadline: Duration = DEADLINE,
    ) {
        post(client, "${subscriptionUrl(config, productId, purchaseToken)}:acknowledge", deadline)
    }

    /** Stops the renewals: the user keeps what was paid for until it ends, and is never charged again. */
    suspend fun cancel(
        client: HttpClient,
        config: GooglePlayConfig,
        productId: String,
        purchaseToken: String,
        deadline: Duration = DEADLINE,
    ) {
        post(client, "${subscriptionUrl(config, productId, purchaseToken)}:cancel", deadline)
    }

    private fun applicationUrl(config: GooglePlayConfig) =
        "${config.apiBaseUrl}/androidpublisher/v3/applications/${config.packageName.encodeURLPathPart()}"

    private fun subscriptionUrl(config: GooglePlayConfig, productId: String, purchaseToken: String) =
        "${applicationUrl(config)}/purchases/subscriptions/${productId.encodeURLPathPart()}" +
            "/tokens/${purchaseToken.encodeURLPathPart()}"

    private suspend fun post(client: HttpClient, url: String, deadline: Duration) {
        val (status, body) = call(deadline) {
            client.post(url) {
                authorized(client)
                contentType(ContentType.Application.Json)
                setBody("{}")
            }
        }

        if (status == 404 || status == 410) throw PlayPurchaseNotFoundException("Google Play answered $status")
        check(status in 200..299) { "Google Play answered $status: ${body.take(300)}" }
    }

    private suspend fun HttpRequestBuilder.authorized(client: HttpClient) {
        attributes.put(UnloggedRequest, Unit)
        bearerAuth(MetadataAccessToken.get(client))
    }

    /** Runs the request and reads its whole body within [deadline]; running out is an error. */
    private suspend fun call(deadline: Duration, request: suspend () -> HttpResponse): Pair<Int, String> =
        withTimeoutOrNull(deadline) {
            val response = request()
            response.status.value to response.bodyAsText()
        } ?: throw IllegalStateException("No complete answer from Google Play within $deadline")

    /**
     * 404 and 410: Google doesn't know the token, or it expired too long ago to be read. A 400 only
     * for the reasons that say the same of the token: any other 400 is an error, retried.
     */
    private fun isUnknownPurchase(status: Int, body: String): Boolean = when (status) {
        404, 410 -> true
        400 -> runCatching { json.decodeFromString(GoogleApiErrorResponse.serializer(), body) }
            .getOrNull()?.error?.errors.orEmpty()
            .any { it.reason in UNKNOWN_PURCHASE_REASONS }
        else -> false
    }
}
