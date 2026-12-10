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
import io.writeopia.connection.UnloggedRequest
import io.writeopia.connection.wrWebClient
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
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
        400 -> runCatching { json.decodeFromString(ErrorResponse.serializer(), body) }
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
 * An access token of the service account the service runs as, with the `androidpublisher` scope,
 * from the metadata server; kept until a minute before it expires.
 */
class MetadataAccessToken(
    private val client: HttpClient,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    private var cached: Pair<String, Long>? = null

    suspend fun get(): String = lock.withLock {
        cached?.let { (token, expiresAt) -> if (now() < expiresAt) return@withLock token }

        val (status, body) = withTimeoutOrNull(5.seconds) {
            val response = client.get(METADATA_TOKEN) {
                url.parameters.append("scopes", SCOPE)
                header("Metadata-Flavor", "Google")
            }
            response.status.value to response.bodyAsText()
        } ?: throw IllegalStateException("No access token from the metadata server within 5s")
        check(status == 200) { "No access token from the metadata server: $status" }

        val token = json.decodeFromString(TokenResponse.serializer(), body)
        cached = token.access_token to now() + (token.expires_in - 60).coerceAtLeast(0) * 1000
        token.access_token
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
