package io.writeopia.auth.paywall

import io.writeopia.billing.store.GooglePlayProducts
import io.writeopia.billing.store.StoreBilling
import io.writeopia.billing.store.StoreProduct
import io.writeopia.billing.store.StorePurchase
import io.writeopia.billing.store.StorePurchaseResult
import kotlinx.coroutines.flow.MutableSharedFlow

class FakeStoreBilling(
    var product: StoreProduct? = StoreProduct(GooglePlayProducts.PREMIUM, "offer-1", "R$ 19,90"),
    var purchaseResult: (accountId: String) -> StorePurchaseResult = { accountId ->
        StorePurchaseResult.Purchased(purchase(token = "token-new", accountId = accountId))
    },
    var owned: List<StorePurchase> = emptyList(),
) : StoreBilling {

    val purchasedFor = mutableListOf<String>()

    override val updates = MutableSharedFlow<StorePurchase>(extraBufferCapacity = 8)

    var productCalls = 0

    override suspend fun product(): StoreProduct? {
        productCalls++
        return product
    }

    override suspend fun purchase(product: StoreProduct, accountId: String): StorePurchaseResult {
        purchasedFor += accountId
        return purchaseResult(accountId)
    }

    override suspend fun purchases(): List<StorePurchase> = owned

    companion object {
        fun purchase(token: String, accountId: String?, pending: Boolean = false) =
            StorePurchase(GooglePlayProducts.PREMIUM, token, accountId, pending)
    }
}
