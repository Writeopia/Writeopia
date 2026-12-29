package io.writeopia.api.core.billing.appstore.model

/**
 * An App Store subscription as the App Store Server API answers it (an item of `lastTransactions`
 * of `GET /inApps/v1/subscriptions/{transactionId}`), with only what billing reads.
 *
 * @property originalTransactionId The subscription: the same across renewals.
 * @property status One of [AppStoreStatus].
 * @property expiresAtMs The end of the period paid for, epoch ms.
 * @property autoRenew Whether it renews at [expiresAtMs] (`autoRenewStatus` of the renewal info).
 * @property appAccountToken The Writeopia user id the app bought it for; null when bought
 * outside the app.
 */
data class AppStoreSubscription(
    val originalTransactionId: String,
    val productId: String,
    val bundleId: String,
    val status: String,
    val expiresAtMs: Long?,
    val autoRenew: Boolean,
    val appAccountToken: String?,
    val environment: AppStoreEnvironment,
)

object AppStoreStatus {
    const val ACTIVE = "ACTIVE"
    const val EXPIRED = "EXPIRED"
    const val BILLING_RETRY = "BILLING_RETRY"
    const val GRACE_PERIOD = "GRACE_PERIOD"
    const val REVOKED = "REVOKED"

    /** Apple's `status` of the Server API (1 to 5). */
    fun fromApple(status: Int): String = when (status) {
        1 -> ACTIVE
        2 -> EXPIRED
        3 -> BILLING_RETRY
        4 -> GRACE_PERIOD
        5 -> REVOKED
        else -> "UNKNOWN_$status"
    }

    /**
     * Whether a subscription in [status] makes the user premium. Active (renewing or not: a
     * cancelled one is active until it expires, and Apple then notifies) and in the grace period;
     * Apple recommends no access while it retries the payment.
     */
    fun grantsPremium(status: String): Boolean = status == ACTIVE || status == GRACE_PERIOD
}
