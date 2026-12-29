package io.writeopia.api.core.billing.appstore

import io.writeopia.api.core.billing.appstore.model.AppStoreEnvironment
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * An App Store Server Notification V2 (`{"signedPayload": "<JWS>"}`), with only what billing
 * reads: which transaction to read again from Apple. Nothing else in it is trusted, so its
 * signature isn't checked.
 *
 * @property type `notificationType`: SUBSCRIBED, DID_RENEW, EXPIRED, REFUND, TEST…
 * @property transactionId The transaction of `data.signedTransactionInfo`; null when there is none (TEST).
 */
data class AppStoreNotification(
    val type: String,
    val subtype: String?,
    val bundleId: String?,
    val environment: AppStoreEnvironment?,
    val transactionId: String?,
) {
    val isTest: Boolean get() = type == "TEST"

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** Throws [IllegalArgumentException] when [body] isn't a readable notification. */
        fun parse(body: String): AppStoreNotification {
            val root = try {
                json.parseToJsonElement(body).jsonObject
            } catch (e: Exception) {
                throw IllegalArgumentException("The notification is not a JSON object", e)
            }
            val signed = requireNotNull(root.string("signedPayload")) { "No signedPayload" }
            val payload = AppleJws.payload(signed)
            val data = payload["data"] as? JsonObject
            val transaction = data?.string("signedTransactionInfo")?.let(AppleJws::payload)

            return AppStoreNotification(
                type = requireNotNull(payload.string("notificationType")) { "No notificationType" },
                subtype = payload.string("subtype"),
                bundleId = data?.string("bundleId") ?: transaction?.string("bundleId"),
                environment = AppStoreEnvironment.fromApple(data?.string("environment") ?: transaction?.string("environment")),
                transactionId = transaction?.string("transactionId") ?: transaction?.string("originalTransactionId"),
            )
        }
    }
}
