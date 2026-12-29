package io.writeopia.api.core.billing.appstore

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.writeopia.api.core.billing.appstore.model.AppStoreConfig
import io.writeopia.api.core.billing.appstore.model.AppStoreEnvironment
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.security.KeyPairGenerator
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/**
 * The App Store Server API in memory, behind a mock engine ([client]): the subscriptions are what
 * the test puts there, each known by its original transaction id and any of its transaction ids,
 * in one environment.
 */
class FakeAppStore {

    data class Subscription(
        val originalTransactionId: String,
        val environment: AppStoreEnvironment,
        val status: Int = 1,
        val expiresAtMs: Long? = System.currentTimeMillis() + 30 * DAY,
        val autoRenew: Boolean = true,
        val appAccountToken: String? = null,
        val productId: String = AppStoreConfig.DEFAULT_PRODUCT_ID,
        val bundleId: String = AppStoreConfig.DEFAULT_BUNDLE_ID,
        val transactionIds: Set<String> = emptySet(),
        /** Subscriptions of the same customer are answered together, in the order put. */
        val customer: String? = null,
    )

    val subscriptions = mutableMapOf<String, Subscription>()

    /** The urls asked, in order. */
    val requests = mutableListOf<HttpRequestData>()
    var fail = false

    /** The `errorCode` of the 404 for an unknown transaction (4040010: not found, for good). */
    var notFoundCode = 4040010L

    private val keyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    val publicKey = keyPair.public as ECPublicKey

    val config = AppStoreConfig(
        issuerId = "issuer-test",
        keyId = "KEY123",
        privateKey = keyPair.private as ECPrivateKey,
        productionBaseUrl = "https://production.test",
        sandboxBaseUrl = "https://sandbox.test",
    )

    val client = HttpClient(MockEngine { request -> answer(request) })

    fun put(
        originalTransactionId: String,
        appAccountToken: String?,
        environment: AppStoreEnvironment = AppStoreEnvironment.PRODUCTION,
        status: Int = 1,
        expiresAtMs: Long? = System.currentTimeMillis() + 30 * DAY,
        autoRenew: Boolean = true,
        productId: String = AppStoreConfig.DEFAULT_PRODUCT_ID,
        bundleId: String = AppStoreConfig.DEFAULT_BUNDLE_ID,
        transactionIds: Set<String> = emptySet(),
        customer: String? = null,
    ) {
        subscriptions[originalTransactionId] = Subscription(
            originalTransactionId, environment, status, expiresAtMs, autoRenew, appAccountToken, productId, bundleId, transactionIds,
            customer,
        )
    }

    fun update(originalTransactionId: String, change: (Subscription) -> Subscription) {
        subscriptions[originalTransactionId] = change(subscriptions.getValue(originalTransactionId))
    }

    private fun MockRequestHandleScope.answer(request: HttpRequestData): HttpResponseData {
        requests += request
        if (fail) return respond("{}", HttpStatusCode.InternalServerError)

        val environment = if (request.url.host == "sandbox.test") AppStoreEnvironment.SANDBOX else AppStoreEnvironment.PRODUCTION
        val transactionId = request.url.segments.last()
        val subscription = subscriptions.values.firstOrNull {
            it.environment == environment && (it.originalTransactionId == transactionId || transactionId in it.transactionIds)
        } ?: return respond("""{"errorCode":$notFoundCode,"errorMessage":"Not found."}""", HttpStatusCode.NotFound)
        val all = subscription.customer
            ?.let { customer -> subscriptions.values.filter { it.environment == environment && it.customer == customer } }
            ?: listOf(subscription)

        return respond(
            answerFor(all).toString(),
            HttpStatusCode.OK,
            headersOf(HttpHeaders.ContentType, "application/json"),
        )
    }

    companion object {
        const val DAY = 24 * 60 * 60 * 1000L

        /** A JWS with [payload], signed with nothing: billing never checks the signature. */
        fun jws(payload: JsonObject): String {
            val encoder = Base64.getUrlEncoder().withoutPadding()
            val header = encoder.encodeToString("""{"alg":"ES256","x5c":[]}""".toByteArray())
            return "$header.${encoder.encodeToString(payload.toString().toByteArray())}.c2lnbmF0dXJl"
        }

        /** The body Apple posts for a notification about [transactionId]. */
        fun notification(
            type: String,
            transactionId: String?,
            bundleId: String = AppStoreConfig.DEFAULT_BUNDLE_ID,
            environment: AppStoreEnvironment = AppStoreEnvironment.PRODUCTION,
        ): String {
            val payload = buildJsonObject {
                put("notificationType", type)
                put("notificationUUID", "uuid-1")
                put(
                    "data",
                    buildJsonObject {
                        put("bundleId", bundleId)
                        put("environment", environment.appleName)
                        transactionId?.let {
                            put(
                                "signedTransactionInfo",
                                jws(
                                    buildJsonObject {
                                        put("transactionId", it)
                                        put("originalTransactionId", it)
                                        put("bundleId", bundleId)
                                    }
                                ),
                            )
                        }
                    },
                )
            }
            return buildJsonObject { put("signedPayload", jws(payload)) }.toString()
        }
    }
}

/** The answer of `GET /inApps/v1/subscriptions/{transactionId}`: [all] in one group. */
private fun answerFor(all: List<FakeAppStore.Subscription>): JsonObject = buildJsonObject {
    put("environment", all.first().environment.appleName)
    put("bundleId", all.first().bundleId)
    putJsonArray("data") {
        addJsonObject {
            put("subscriptionGroupIdentifier", "21000000")
            putJsonArray("lastTransactions") {
                all.forEach { add(it.lastTransaction()) }
            }
        }
    }
}

private fun FakeAppStore.Subscription.lastTransaction(): JsonObject = buildJsonObject {
    put("originalTransactionId", originalTransactionId)
    put("status", status)
    put(
        "signedTransactionInfo",
        FakeAppStore.jws(
            buildJsonObject {
                put("transactionId", transactionIds.firstOrNull() ?: originalTransactionId)
                put("originalTransactionId", originalTransactionId)
                put("bundleId", bundleId)
                put("productId", productId)
                expiresAtMs?.let { put("expiresDate", it) }
                appAccountToken?.let { put("appAccountToken", it) }
                put("environment", environment.appleName)
            }
        ),
    )
    put(
        "signedRenewalInfo",
        FakeAppStore.jws(
            buildJsonObject {
                put("originalTransactionId", originalTransactionId)
                put("autoRenewStatus", if (autoRenew) 1 else 0)
            }
        ),
    )
}
