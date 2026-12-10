package io.writeopia.api.core.billing.googleplay

/** Google Play in memory: the subscriptions are what the test puts there. */
class FakeGooglePlayGateway : GooglePlayGateway {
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

    override suspend fun subscription(purchaseToken: String): PlaySubscription {
        if (failSubscription) throw IllegalStateException("Google Play is down")
        val answer = subscriptions[purchaseToken] ?: throw PlayPurchaseNotFoundException("404")
        afterRead?.let { hook ->
            afterRead = null
            hook()
        }
        return answer
    }

    override suspend fun acknowledge(productId: String, purchaseToken: String) {
        onAcknowledge(purchaseToken)
        if (failAcknowledge) throw IllegalStateException("Google Play is down")
        acknowledged += purchaseToken
        subscriptions[purchaseToken] = subscriptions.getValue(purchaseToken).copy(acknowledged = true)
    }

    override suspend fun cancel(productId: String, purchaseToken: String) {
        if (failCancel) throw IllegalStateException("Google Play is down")
        if (cancelNotFound) throw PlayPurchaseNotFoundException("404")
        cancelled += purchaseToken
        subscriptions[purchaseToken]?.let {
            subscriptions[purchaseToken] = it.copy(state = PlaySubscriptionState.CANCELED)
        }
    }

    fun put(
        token: String,
        accountId: String?,
        state: String = PlaySubscriptionState.ACTIVE,
        expiryTimeMs: Long? = System.currentTimeMillis() + 30 * DAY,
        acknowledged: Boolean = false,
        productId: String = "premium",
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
