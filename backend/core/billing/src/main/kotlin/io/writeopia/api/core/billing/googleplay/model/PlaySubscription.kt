package io.writeopia.api.core.billing.googleplay.model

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
