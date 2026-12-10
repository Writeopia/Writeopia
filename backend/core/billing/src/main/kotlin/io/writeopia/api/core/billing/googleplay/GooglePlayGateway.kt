package io.writeopia.api.core.billing.googleplay

/**
 * The few Google Play Developer API calls billing makes (`androidpublisher` v3).
 * [GooglePlayApiGateway] makes them over the network; the tests use a fake.
 *
 * The calls suspend; the service runs them on the IO dispatcher with its blocking database work.
 */
interface GooglePlayGateway {

    /**
     * The subscription of [purchaseToken], as Google has it now (`purchases.subscriptionsv2.get`).
     * Throws [PlayPurchaseNotFoundException] when Google doesn't know the token.
     */
    suspend fun subscription(purchaseToken: String): PlaySubscription

    /**
     * Acknowledges the purchase: Google refunds a subscription purchase not acknowledged within
     * three days.
     */
    suspend fun acknowledge(productId: String, purchaseToken: String)

    /** Stops the renewals: the user keeps what was paid for until it ends, and is never charged again. */
    suspend fun cancel(productId: String, purchaseToken: String)
}

/**
 * A Play subscription purchase (`SubscriptionPurchaseV2`), with only what billing reads.
 *
 * @property state The `subscriptionState`, one of [PlaySubscriptionState].
 * @property productIds The products of its line items.
 * @property expiryTimeMs The end of the period paid for (the latest of the line items), epoch ms.
 * @property accountId The obfuscated account id the app set: the Writeopia user id.
 * @property acknowledged Whether the purchase was acknowledged.
 * @property linkedPurchaseToken The purchase this one replaced (a resubscription, a plan change).
 */
data class PlaySubscription(
    val state: String,
    val productIds: List<String>,
    val expiryTimeMs: Long?,
    val accountId: String?,
    val acknowledged: Boolean,
    val linkedPurchaseToken: String? = null,
)

/** Google answered that it doesn't know the purchase token (never issued, or long expired). */
class PlayPurchaseNotFoundException(message: String) : Exception(message)

object PlaySubscriptionState {
    const val PENDING = "SUBSCRIPTION_STATE_PENDING"
    const val ACTIVE = "SUBSCRIPTION_STATE_ACTIVE"
    const val PAUSED = "SUBSCRIPTION_STATE_PAUSED"
    const val IN_GRACE_PERIOD = "SUBSCRIPTION_STATE_IN_GRACE_PERIOD"
    const val ON_HOLD = "SUBSCRIPTION_STATE_ON_HOLD"
    const val CANCELED = "SUBSCRIPTION_STATE_CANCELED"
    const val EXPIRED = "SUBSCRIPTION_STATE_EXPIRED"

    /** Not Google's: a later purchase took the place of this one (its `linkedPurchaseToken`). */
    const val REPLACED = "REPLACED"

    /** States in which the subscription still renews: cancelled when the account is deleted. */
    val RENEWING = setOf(PENDING, ACTIVE, PAUSED, IN_GRACE_PERIOD, ON_HOLD)

    /**
     * Whether a subscription in [state] makes the user premium at [now]. A cancelled one keeps it
     * until the end of the period paid for; Google sends a notification when it expires. On hold
     * and paused, the payment failed or the user paused: no access, as Google recommends.
     */
    fun grantsPremium(state: String, expiryTimeMs: Long?, now: Long): Boolean = when (state) {
        ACTIVE, IN_GRACE_PERIOD -> true
        CANCELED -> expiryTimeMs != null && expiryTimeMs > now
        else -> false
    }
}
