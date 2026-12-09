package io.writeopia.api.core.billing.googleplay

/** Google Play in memory: the subscriptions are what the test puts there. */
class FakeGooglePlayGateway : GooglePlayGateway {
    val subscriptions = mutableMapOf<String, PlaySubscription>()
    val acknowledged = mutableListOf<String>()
    val cancelled = mutableListOf<String>()
    var failSubscription = false
    var failAcknowledge = false
    var failCancel = false

    /** Runs when a purchase is acknowledged: lets a test have Google acknowledge it meanwhile. */
    var onAcknowledge: (String) -> Unit = {}

    override fun subscription(purchaseToken: String): PlaySubscription {
        if (failSubscription) throw IllegalStateException("Google Play is down")
        return subscriptions[purchaseToken] ?: throw PlayPurchaseNotFoundException("404")
    }

    override fun acknowledge(productId: String, purchaseToken: String) {
        onAcknowledge(purchaseToken)
        if (failAcknowledge) throw IllegalStateException("Google Play is down")
        acknowledged += purchaseToken
        subscriptions[purchaseToken] = subscriptions.getValue(purchaseToken).copy(acknowledged = true)
    }

    override fun cancel(productId: String, purchaseToken: String) {
        if (failCancel) throw IllegalStateException("Google Play is down")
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
