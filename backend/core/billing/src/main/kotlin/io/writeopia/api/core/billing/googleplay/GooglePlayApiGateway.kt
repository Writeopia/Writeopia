package io.writeopia.api.core.billing.googleplay

import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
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
import io.writeopia.connection.UnloggedRequest
import io.writeopia.connection.wrWebClient
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The Google Play Developer API over HTTP, called as the service account of the billing service:
 * its access token comes from the metadata server of Cloud Run ([accessToken]), with the
 * `androidpublisher` scope. That account must be invited in the Play Console (Users and
 * permissions) with "View financial data" and "Manage orders and subscriptions".
 *
 * Calls go through the client the services share ([wrWebClient]), kept out of its logs: their
 * urls carry the purchase token, which Google asks to keep private.
 */
class GooglePlayApiGateway(
    private val config: GooglePlayConfig,
    private val client: HttpClient = wrWebClient,
    /** The most a call may take, its whole body read; then the exchange is cancelled. */
    private val deadline: Duration = 20.seconds,
    private val accessToken: suspend () -> String = MetadataAccessToken(client)::get,
) : GooglePlayGateway {

    private val json = Json { ignoreUnknownKeys = true }

    private val applicationUrl: String
        get() = "${config.apiBaseUrl}/androidpublisher/v3/applications/${config.packageName.encodeURLPathPart()}"

    override suspend fun subscription(purchaseToken: String): PlaySubscription {
        val (status, body) = call {
            client.get("$applicationUrl/purchases/subscriptionsv2/tokens/${purchaseToken.encodeURLPathPart()}") {
                authorized()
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

    override suspend fun acknowledge(productId: String, purchaseToken: String) {
        post("${subscriptionUrl(productId, purchaseToken)}:acknowledge")
    }

    override suspend fun cancel(productId: String, purchaseToken: String) {
        post("${subscriptionUrl(productId, purchaseToken)}:cancel")
    }

    private fun subscriptionUrl(productId: String, purchaseToken: String) =
        "$applicationUrl/purchases/subscriptions/${productId.encodeURLPathPart()}/tokens/${purchaseToken.encodeURLPathPart()}"

    private suspend fun post(url: String) {
        val (status, body) = call {
            client.post(url) {
                authorized()
                contentType(ContentType.Application.Json)
                setBody("{}")
            }
        }

        if (status == 404 || status == 410) throw PlayPurchaseNotFoundException("Google Play answered $status")
        check(status in 200..299) { "Google Play answered $status: ${body.take(300)}" }
    }

    private suspend fun HttpRequestBuilder.authorized() {
        attributes.put(UnloggedRequest, Unit)
        bearerAuth(accessToken())
    }

    /**
     * Runs the request and reads its whole body within [deadline]: running out cancels the
     * exchange, a body that stalls after the headers included. The timeout is answered as an
     * error, never as a cancellation of the caller.
     */
    private suspend fun call(request: suspend () -> HttpResponse): Pair<Int, String> =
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

    private companion object {
        val UNKNOWN_PURCHASE_REASONS = setOf("subscriptionExpired", "productNotOwnedByUser", "invalidValue")
    }
}
