package io.writeopia.sdk.serialization.request

import kotlinx.serialization.Serializable

/**
 * A Google Play subscription bought in the Android app, sent by the app so the backend can check
 * it with Google (`purchases.subscriptionsv2`), acknowledge it and make the user premium. The
 * purchase carries the Writeopia user id as its obfuscated account id, which the backend compares
 * with the signed-in user.
 *
 * @property productId The Play product, such as "premium".
 * @property purchaseToken The token Google Play gave the purchase.
 */
@Serializable
data class GooglePlayPurchaseRequest(
    val productId: String,
    val purchaseToken: String,
)
