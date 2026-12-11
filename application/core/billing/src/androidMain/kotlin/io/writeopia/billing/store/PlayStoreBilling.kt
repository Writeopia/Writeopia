package io.writeopia.billing.store

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.lang.ref.WeakReference
import kotlin.coroutines.resume

/**
 * Google Play billing. One connection to Play for the whole app ([connection]); the activity,
 * needed only to show the purchase sheet, is held weakly, since view models outlive it.
 */
class PlayStoreBilling(activity: Activity) : StoreBilling {

    private val connection = PlayBillingConnection.get(activity)

    private val activityRef = WeakReference(activity)

    override val updates: Flow<StorePurchase> = connection.updates

    override suspend fun product(): StoreProduct? = connection.productDetails()?.toStoreProduct()

    /**
     * Reads the product again before showing the sheet: the offers a user may buy change (a free
     * trial already used, a price changed), and the offer token must come from the same details
     * as the product given to Play. [product] only says that the paywall offered it.
     */
    override suspend fun purchase(product: StoreProduct, accountId: String): StorePurchaseResult {
        val activity = activityRef.get()
            ?: return StorePurchaseResult.Failed("The screen is gone")
        val details = connection.productDetails(refresh = true)
            ?: return StorePurchaseResult.Failed("Google Play doesn't sell the subscription here")
        val offer = details.toStoreProduct()
            ?: return StorePurchaseResult.Failed("Google Play has no monthly plan to sell")

        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(
                    BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(details)
                        .setOfferToken(offer.offerToken)
                        .build()
                )
            )
            // Ties the purchase to the Writeopia account: the backend compares it with the user
            // who sends it, so a purchase can't be claimed by another account.
            .setObfuscatedAccountId(accountId)
            .build()

        val (result, purchases) = connection.launch(activity, params)

        return when (result.responseCode) {
            BillingResponseCode.OK -> {
                val purchase = purchases
                    ?.firstOrNull { GooglePlayProducts.PREMIUM in it.products }
                    ?.toStorePurchase()

                when {
                    purchase == null -> StorePurchaseResult.Failed("Google Play answered no purchase")
                    purchase.pending -> StorePurchaseResult.Pending
                    else -> StorePurchaseResult.Purchased(purchase)
                }
            }

            BillingResponseCode.USER_CANCELED -> StorePurchaseResult.Cancelled
            BillingResponseCode.ITEM_ALREADY_OWNED -> StorePurchaseResult.AlreadyOwned
            else -> {
                Log.w(TAG, "Purchase failed: ${result.responseCode} ${result.debugMessage}")
                StorePurchaseResult.Failed(result.debugMessage)
            }
        }
    }

    override suspend fun purchases(): List<StorePurchase> = connection.purchases()
}

/** The monthly plan of the product, with the offer this user should get; null without one. */
private fun ProductDetails.toStoreProduct(): StoreProduct? {
    val offers = subscriptionOfferDetails
        ?.filter { it.basePlanId == GooglePlayProducts.MONTHLY_BASE_PLAN }
        .orEmpty()

    // Play lists only the offers this user is eligible to: one with an id (a free trial, an
    // introductory price) is better for them than the bare base plan.
    val offer = offers.firstOrNull { it.offerId != null } ?: offers.firstOrNull() ?: return null
    val recurring = offer.pricingPhases.pricingPhaseList.lastOrNull() ?: return null

    return StoreProduct(
        productId = productId,
        offerToken = offer.offerToken,
        formattedPrice = recurring.formattedPrice,
    )
}

/**
 * The app's single [BillingClient]. Play delivers every purchase to one listener: the answer of
 * the sheet being shown goes to [launch], the others (a pending payment that went through) to
 * [updates].
 */
internal class PlayBillingConnection private constructor(context: Context) {

    private val _updates = MutableSharedFlow<StorePurchase>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val updates: Flow<StorePurchase> = _updates.asSharedFlow()

    private val lock = Any()
    private var sheetAnswer: CompletableDeferred<Pair<BillingResult, List<Purchase>?>>? = null

    private val client: BillingClient = BillingClient.newBuilder(context)
        .setListener { result, purchases ->
            val waiting = synchronized(lock) { sheetAnswer.also { sheetAnswer = null } }

            if (waiting != null) {
                waiting.complete(result to purchases)
            } else if (result.responseCode == BillingResponseCode.OK) {
                purchases.orEmpty()
                    .filter { GooglePlayProducts.PREMIUM in it.products }
                    .forEach { _updates.tryEmit(it.toStorePurchase()) }
            }
        }
        // Required by Play, even though only subscriptions are sold.
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    private val connectMutex = Mutex()
    private val detailsMutex = Mutex()
    private var details: ProductDetails? = null

    private suspend fun connect(): Boolean = connectMutex.withLock {
        if (client.isReady) return@withLock true

        suspendCancellableCoroutine { continuation ->
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (result.responseCode != BillingResponseCode.OK) {
                        Log.w(TAG, "Play billing unavailable: ${result.responseCode} ${result.debugMessage}")
                    }
                    if (continuation.isActive) {
                        continuation.resume(result.responseCode == BillingResponseCode.OK)
                    }
                }

                override fun onBillingServiceDisconnected() {
                    // Reconnected by Play itself (enableAutoServiceReconnection).
                }
            })
        }
    }

    /** The subscription as Play sells it to this user; kept once read, read again with [refresh]. */
    suspend fun productDetails(refresh: Boolean = false): ProductDetails? = detailsMutex.withLock {
        if (!refresh) details?.let { return@withLock it }
        if (!connect()) return@withLock null

        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(
                listOf(
                    QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(GooglePlayProducts.PREMIUM)
                        .setProductType(BillingClient.ProductType.SUBS)
                        .build()
                )
            )
            .build()

        val result = client.queryProductDetails(params)
        if (result.billingResult.responseCode != BillingResponseCode.OK) {
            Log.w(TAG, "Product unavailable: ${result.billingResult.debugMessage}")
        }

        result.productDetailsList?.firstOrNull().also { details = it }
    }

    suspend fun launch(
        activity: Activity,
        params: BillingFlowParams,
    ): Pair<BillingResult, List<Purchase>?> {
        if (!connect()) {
            return BillingResult.newBuilder()
                .setResponseCode(BillingResponseCode.BILLING_UNAVAILABLE)
                .setDebugMessage("Google Play is not available")
                .build() to null
        }

        val answer = CompletableDeferred<Pair<BillingResult, List<Purchase>?>>()
        synchronized(lock) { sheetAnswer = answer }

        // Whatever ends the wait (no sheet, the caller gone), an answer that comes later goes to
        // [updates], so no purchase is lost.
        try {
            val launched = client.launchBillingFlow(activity, params)
            if (launched.responseCode != BillingResponseCode.OK) return launched to null

            return answer.await()
        } finally {
            synchronized(lock) { if (sheetAnswer === answer) sheetAnswer = null }
        }
    }

    suspend fun purchases(): List<StorePurchase> {
        if (!connect()) return emptyList()

        val result = client.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()
        )

        return result.purchasesList
            .filter { GooglePlayProducts.PREMIUM in it.products }
            .map { it.toStorePurchase() }
    }

    companion object {
        @Volatile
        private var instance: PlayBillingConnection? = null

        fun get(context: Context): PlayBillingConnection =
            instance ?: synchronized(this) {
                instance ?: PlayBillingConnection(context.applicationContext).also { instance = it }
            }
    }
}

private fun Purchase.toStorePurchase() = StorePurchase(
    productId = GooglePlayProducts.PREMIUM,
    purchaseToken = purchaseToken,
    accountId = accountIdentifiers?.obfuscatedAccountId,
    pending = purchaseState == Purchase.PurchaseState.PENDING,
)

private const val TAG = "PlayBilling"
