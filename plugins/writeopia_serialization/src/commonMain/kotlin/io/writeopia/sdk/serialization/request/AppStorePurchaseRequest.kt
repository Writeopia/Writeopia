package io.writeopia.sdk.serialization.request

import kotlinx.serialization.Serializable

/**
 * An App Store subscription bought in the native iOS/macOS app, sent by the app so the backend can
 * read it from the App Store Server API and make the user premium. The purchase carries the
 * Writeopia user id as its `appAccountToken`, which the backend compares with the signed-in user.
 *
 * @property transactionId Any transaction of the subscription (StoreKit 2 `Transaction.id`).
 */
@Serializable
data class AppStorePurchaseRequest(
    val transactionId: String,
)
