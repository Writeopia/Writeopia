package io.writeopia.api.core.billing.googleplay.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A real-time developer notification, the `data` of the Pub/Sub message Google Play publishes to
 * the topic set in the Play Console (Monetization setup). Only the purchase token matters: the
 * subscription is read again from Google, whatever the notification says happened.
 */
@Serializable
data class PlayDeveloperNotification(
    val packageName: String? = null,
    val subscriptionNotification: PurchaseNotification? = null,
    val voidedPurchaseNotification: VoidedPurchaseNotification? = null,
    val testNotification: TestNotification? = null,
) {
    @Serializable
    data class PurchaseNotification(val purchaseToken: String, val subscriptionId: String? = null)

    /** A refund or a chargeback. [productType] 1 is a subscription. */
    @Serializable
    data class VoidedPurchaseNotification(val purchaseToken: String, val productType: Int? = null)

    /** Sent by "Send test notification" in the Play Console. */
    @Serializable
    data class TestNotification(val version: String? = null)

    /** The token of the subscription purchase this notification is about, if any. */
    val subscriptionPurchaseToken: String?
        get() = subscriptionNotification?.purchaseToken
            ?: voidedPurchaseNotification?.takeIf { it.productType == SUBSCRIPTION }?.purchaseToken

    companion object {
        private const val SUBSCRIPTION = 1
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(data: String): PlayDeveloperNotification = json.decodeFromString(serializer(), data)
    }
}
