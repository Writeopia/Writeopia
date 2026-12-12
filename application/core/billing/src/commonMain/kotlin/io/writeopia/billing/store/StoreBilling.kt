package io.writeopia.billing.store

import kotlinx.coroutines.flow.Flow

/**
 * The products set up in the Play Console (Monetize → Products → Subscriptions). The backend
 * accepts only these.
 */
object GooglePlayProducts {
    /** The subscription. */
    const val PREMIUM = "writeopia_premium"

    /** Its monthly auto-renewing base plan. */
    const val MONTHLY_BASE_PLAN = "writeopia-premium-plan"
}

/**
 * The monthly subscription as the store sells it to this user.
 *
 * @property productId The store product, [GooglePlayProducts.PREMIUM].
 * @property offerToken The offer to buy: an offer the user is eligible to (a free trial) when the
 * base plan has one, else the base plan.
 * @property formattedPrice The recurring price as the store writes it for the user ("R$ 24,90").
 */
data class StoreProduct(
    val productId: String,
    val offerToken: String,
    val formattedPrice: String,
)

/**
 * A subscription the store has for the store account on this device.
 *
 * @property accountId The Writeopia user id it was bought for (the obfuscated account id); null
 * when the purchase carries none.
 * @property pending Bought but not paid yet (a payment method that confirms later): the backend
 * can't make the user premium yet.
 */
data class StorePurchase(
    val productId: String,
    val purchaseToken: String,
    val accountId: String?,
    val pending: Boolean,
)

sealed interface StorePurchaseResult {
    data class Purchased(val purchase: StorePurchase) : StorePurchaseResult

    /** Bought, waiting for the payment: it arrives later in [StoreBilling.updates]. */
    data object Pending : StorePurchaseResult

    /** The user closed the store's sheet. Nothing to report. */
    data object Cancelled : StorePurchaseResult

    /** The store account already has the subscription: it is in [StoreBilling.purchases]. */
    data object AlreadyOwned : StorePurchaseResult

    data class Failed(val message: String) : StorePurchaseResult
}

/**
 * The store's own billing, Google Play on Android: an app installed from Play must sell its
 * subscription there. The store only takes the payment; the backend checks each purchase with the
 * store and decides who is premium, so every purchase goes to `BillingApi.confirmGooglePlayPurchase`.
 */
interface StoreBilling {

    /** The subscription with its price, or null when the store can't sell it here. */
    suspend fun product(): StoreProduct?

    /**
     * Opens the store's purchase sheet for [product], bought for [accountId] (the Writeopia user
     * id, which the backend checks), and waits for the answer.
     */
    suspend fun purchase(product: StoreProduct, accountId: String): StorePurchaseResult

    /** The subscriptions of the store account, paid or pending. Empty when the store can't tell. */
    suspend fun purchases(): List<StorePurchase>

    /**
     * Purchases that arrive outside [purchase]: a pending payment that went through, or one the
     * store delivers again.
     */
    val updates: Flow<StorePurchase>
}
