package io.writeopia.api.core.billing.googleplay

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.writeopia.api.core.billing.googleplay.model.PlaySubscription
import io.writeopia.api.core.billing.googleplay.model.PlaySubscriptionState
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Instant

/**
 * Google Play in memory, behind a mock engine ([client]) that answers like the Developer API and
 * the metadata server: the subscriptions are what the test puts there.
 */
class FakeGooglePlay {
    val subscriptions = mutableMapOf<String, PlaySubscription>()
    val acknowledged = mutableListOf<String>()
    val cancelled = mutableListOf<String>()
    var failSubscription = false
    var failAcknowledge = false
    var failCancel = false

    /** Cancelling answers that Google doesn't know the purchase (not an outage). */
    var cancelNotFound = false

    /**
     * Runs once a read has its answer, before it is returned: lets a test have another read of the
     * same token finish first. Cleared before it runs.
     */
    var afterRead: (suspend () -> Unit)? = null

    /** Runs when a purchase is acknowledged: lets a test have Google acknowledge it meanwhile. */
    var onAcknowledge: (String) -> Unit = {}

    val client = HttpClient(MockEngine { request -> answer(request) })

    private suspend fun MockRequestHandleScope.answer(request: HttpRequestData): HttpResponseData {
        if (request.url.host == "metadata.google.internal") {
            return json("""{"access_token":"access-token","expires_in":3600,"token_type":"Bearer"}""")
        }

        val segments = request.url.segments
        return if (request.method == HttpMethod.Get) {
            read(token = segments.last())
        } else {
            val (token, action) = segments.last().split(':', limit = 2)
            if (action == "acknowledge") acknowledge(token) else cancel(token)
        }
    }

    private suspend fun MockRequestHandleScope.read(token: String): HttpResponseData {
        if (failSubscription) return error(HttpStatusCode.InternalServerError)
        val subscription = subscriptions[token] ?: return error(HttpStatusCode.NotFound)
        val answer = json(subscription.toJson())
        afterRead?.let { hook ->
            afterRead = null
            hook()
        }
        return answer
    }

    private fun MockRequestHandleScope.acknowledge(token: String): HttpResponseData {
        onAcknowledge(token)
        if (failAcknowledge) return error(HttpStatusCode.InternalServerError)
        acknowledged += token
        subscriptions[token] = subscriptions.getValue(token).copy(acknowledged = true)
        return json("{}")
    }

    private fun MockRequestHandleScope.cancel(token: String): HttpResponseData {
        if (failCancel) return error(HttpStatusCode.InternalServerError)
        if (cancelNotFound) return error(HttpStatusCode.NotFound)
        cancelled += token
        subscriptions[token]?.let {
            subscriptions[token] = it.copy(state = PlaySubscriptionState.CANCELED)
        }
        return json("{}")
    }

    private fun MockRequestHandleScope.json(body: String) =
        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun MockRequestHandleScope.error(status: HttpStatusCode) =
        respond("""{"error":{"code":${status.value}}}""", status, headersOf(HttpHeaders.ContentType, "application/json"))

    fun put(
        token: String,
        accountId: String?,
        state: String = PlaySubscriptionState.ACTIVE,
        expiryTimeMs: Long? = System.currentTimeMillis() + 30 * DAY,
        acknowledged: Boolean = false,
        productId: String = "writeopia_premium",
        linkedPurchaseToken: String? = null,
    ) {
        subscriptions[token] = PlaySubscription(
            state = state,
            productIds = listOf(productId),
            expiryTimeMs = expiryTimeMs,
            accountId = accountId,
            acknowledged = acknowledged,
            linkedPurchaseToken = linkedPurchaseToken,
        )
    }

    companion object {
        const val DAY = 24 * 60 * 60 * 1000L
    }
}

/** The subscription as `purchases.subscriptionsv2.get` writes it. */
private fun PlaySubscription.toJson(): String = buildJsonObject {
    put("subscriptionState", state)
    put(
        "acknowledgementState",
        if (acknowledged) "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED" else "ACKNOWLEDGEMENT_STATE_PENDING",
    )
    linkedPurchaseToken?.let { put("linkedPurchaseToken", it) }
    accountId?.let { id -> putJsonObject("externalAccountIdentifiers") { put("obfuscatedExternalAccountId", id) } }
    putJsonArray("lineItems") {
        productIds.forEach { productId ->
            addJsonObject {
                put("productId", productId)
                expiryTimeMs?.let { put("expiryTime", Instant.ofEpochMilli(it).toString()) }
            }
        }
    }
}.toString()
