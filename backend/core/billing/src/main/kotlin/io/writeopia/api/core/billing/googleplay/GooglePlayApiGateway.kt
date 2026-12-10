package io.writeopia.api.core.billing.googleplay

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * The Google Play Developer API over HTTP, called as the service account of the billing service:
 * its access token comes from the metadata server of Cloud Run ([accessToken]), with the
 * `androidpublisher` scope. That account must be invited in the Play Console (Users and
 * permissions) with "View financial data" and "Manage orders and subscriptions".
 */
class GooglePlayApiGateway(
    private val config: GooglePlayConfig,
    private val client: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(),
    /** The most a call may take, its whole body read; then the exchange is cancelled. */
    private val deadline: Duration = Duration.ofSeconds(20),
    private val accessToken: () -> String = MetadataAccessToken(client)::get,
) : GooglePlayGateway {

    private val json = Json { ignoreUnknownKeys = true }

    private val applicationUrl: String
        get() = "${config.apiBaseUrl}/androidpublisher/v3/applications/${encode(config.packageName)}"

    override fun subscription(purchaseToken: String): PlaySubscription {
        val response = send(
            HttpRequest.newBuilder(URI("$applicationUrl/purchases/subscriptionsv2/tokens/${encode(purchaseToken)}")).GET()
        )

        if (isUnknownPurchase(response)) {
            throw PlayPurchaseNotFoundException("Google Play answered ${response.statusCode()}")
        }
        check(response.statusCode() in 200..299) {
            "Google Play answered ${response.statusCode()}: ${response.body().take(300)}"
        }

        val purchase = json.decodeFromString(SubscriptionPurchaseV2.serializer(), response.body())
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

    override fun acknowledge(productId: String, purchaseToken: String) {
        post("${subscriptionUrl(productId, purchaseToken)}:acknowledge")
    }

    override fun cancel(productId: String, purchaseToken: String) {
        post("${subscriptionUrl(productId, purchaseToken)}:cancel")
    }

    private fun subscriptionUrl(productId: String, purchaseToken: String) =
        "$applicationUrl/purchases/subscriptions/${encode(productId)}/tokens/${encode(purchaseToken)}"

    private fun post(url: String) {
        val response = send(
            HttpRequest.newBuilder(URI(url))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}"))
        )
        if (response.statusCode() in setOf(404, 410)) {
            throw PlayPurchaseNotFoundException("Google Play answered ${response.statusCode()}")
        }
        check(response.statusCode() in 200..299) {
            "Google Play answered ${response.statusCode()}: ${response.body().take(300)}"
        }
    }

    private fun send(request: HttpRequest.Builder): HttpResponse<String> =
        client.sendWithin(
            request.header("Authorization", "Bearer ${accessToken()}").timeout(deadline).build(),
            deadline,
        )

    /**
     * 404 and 410: Google doesn't know the token, or it expired too long ago to be read. A 400 only
     * for the reasons that say the same of the token: any other 400 is an error, retried.
     */
    private fun isUnknownPurchase(response: HttpResponse<String>): Boolean = when (response.statusCode()) {
        404, 410 -> true
        400 -> runCatching { json.decodeFromString(ErrorResponse.serializer(), response.body()) }
            .getOrNull()?.error?.errors.orEmpty()
            .any { it.reason in UNKNOWN_PURCHASE_REASONS }
        else -> false
    }

    @Serializable
    private data class ErrorResponse(val error: ErrorBody? = null)

    @Serializable
    private data class ErrorBody(val errors: List<ErrorItem> = emptyList())

    @Serializable
    private data class ErrorItem(val reason: String? = null)

    private fun encode(value: String) = URLEncoder.encode(value, Charsets.UTF_8).replace("+", "%20")

    @Serializable
    private data class SubscriptionPurchaseV2(
        val subscriptionState: String? = null,
        val acknowledgementState: String? = null,
        val linkedPurchaseToken: String? = null,
        val externalAccountIdentifiers: ExternalAccountIdentifiers? = null,
        val lineItems: List<LineItem> = emptyList(),
    )

    @Serializable
    private data class ExternalAccountIdentifiers(val obfuscatedExternalAccountId: String? = null)

    @Serializable
    private data class LineItem(val productId: String? = null, val expiryTime: String? = null)

    private companion object {
        val UNKNOWN_PURCHASE_REASONS = setOf("subscriptionExpired", "productNotOwnedByUser", "invalidValue")
    }
}

/**
 * Sends [request] and reads its whole body within [deadline], cancelling the exchange when it
 * runs out. `HttpRequest.timeout` alone stops waiting at the headers, not for a body that stalls.
 */
internal fun HttpClient.sendWithin(request: HttpRequest, deadline: Duration): HttpResponse<String> {
    val exchange = sendAsync(request, HttpResponse.BodyHandlers.ofString())
    return try {
        exchange.get(deadline.toMillis(), TimeUnit.MILLISECONDS)
    } catch (e: TimeoutException) {
        exchange.cancel(true)
        throw HttpTimeoutException("No complete answer from ${request.uri().host} within $deadline")
    } catch (e: InterruptedException) {
        exchange.cancel(true)
        Thread.currentThread().interrupt()
        throw e
    } catch (e: ExecutionException) {
        throw e.cause ?: e
    }
}

/**
 * An access token of the service account the service runs as, with the `androidpublisher` scope,
 * from the metadata server; kept until a minute before it expires.
 */
class MetadataAccessToken(
    private val client: HttpClient,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private var cached: Pair<String, Long>? = null

    @Synchronized
    fun get(): String {
        cached?.let { (token, expiresAt) -> if (now() < expiresAt) return token }

        val request = HttpRequest.newBuilder(URI("$METADATA_TOKEN?scopes=$SCOPE"))
            .header("Metadata-Flavor", "Google")
            .timeout(Duration.ofSeconds(5))
            .GET()
            .build()
        val response = client.sendWithin(request, Duration.ofSeconds(5))
        check(response.statusCode() == 200) { "No access token from the metadata server: ${response.statusCode()}" }

        val token = json.decodeFromString(TokenResponse.serializer(), response.body())
        cached = token.access_token to now() + (token.expires_in - 60).coerceAtLeast(0) * 1000
        return token.access_token
    }

    @Suppress("PropertyName")
    @Serializable
    private data class TokenResponse(val access_token: String, val expires_in: Long)

    private companion object {
        const val METADATA_TOKEN =
            "http://metadata.google.internal/computeMetadata/v1/instance/service-accounts/default/token"
        const val SCOPE = "https://www.googleapis.com/auth/androidpublisher"
    }
}
