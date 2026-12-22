package io.writeopia.auth.paywall

import androidx.compose.ui.text.intl.LocaleList
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.writeopia.auth.core.data.AuthApi
import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.billing.BillingApi
import io.writeopia.billing.CheckoutAlreadyPremium
import io.writeopia.billing.CheckoutCurrencyLocked
import io.writeopia.billing.GooglePlayPurchaseOwnedElsewhere
import io.writeopia.billing.store.StoreBilling
import io.writeopia.billing.store.StorePurchase
import io.writeopia.billing.store.StorePurchaseResult
import io.writeopia.billing.store.StoreProduct
import io.writeopia.billing.suggestedPrice
import io.writeopia.sdk.models.user.Tier
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.serialization.response.BillingPricesResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * What the paywall shows.
 *
 * @property checking Asking the backend whether the user is premium.
 * @property answered The backend answered at least once: until then, there is nothing to show.
 * @property premium The backend said the user is premium: the sign-in goes on.
 * @property monthlyPrice The price of the subscription in the user's currency, as the server wrote
 * it for the user's languages ("R$ 24,90") from Stripe, or as the store writes it where the app
 * sells through the store; null while unknown (or when it can't be read), so the price line is
 * hidden.
 * @property sellsInStore The app sells the subscription through the store (Google Play): the
 * Stripe price is never shown.
 * @property canSubscribe The store sells the subscription here: the paywall offers to buy it.
 * @property canCheckout The subscription is paid with Stripe Checkout in the browser here (the
 * desktop app): the paywall offers to subscribe there.
 * @property openingCheckout Asking the backend for the Checkout page.
 * @property checkoutOpened The Checkout page was opened in the browser: the paywall waits for the
 * payment, asking the backend now and then, and goes on by itself once it is premium.
 * @property checkoutFailed The Checkout page couldn't be had.
 * @property purchasing The store's purchase sheet is open, or its purchase is being confirmed.
 * @property purchaseMessage What became of the last purchase, when there is something to say.
 * @property failed The check failed: the user can only retry, never go through.
 * @property stillNotPremium A check asked by the user ("check again") found no subscription yet.
 * @property signOutFailed Signing out failed: the user is still signed in.
 */
data class PaywallState(
    val checking: Boolean = true,
    val answered: Boolean = false,
    val premium: Boolean = false,
    val monthlyPrice: String? = null,
    val sellsInStore: Boolean = false,
    val canSubscribe: Boolean = false,
    val canCheckout: Boolean = false,
    val openingCheckout: Boolean = false,
    val checkoutOpened: Boolean = false,
    val checkoutFailed: Boolean = false,
    val purchasing: Boolean = false,
    val purchaseMessage: PurchaseMessage? = null,
    val failed: Boolean = false,
    val stillNotPremium: Boolean = false,
    val signOutFailed: Boolean = false,
)

enum class PurchaseMessage {
    /** Bought, waiting for the payment: premium starts once the store has it. */
    PENDING,

    /** The store couldn't complete the purchase. */
    FAILED,

    /** The backend couldn't confirm the purchase (unreachable, or the purchase was refused). */
    NOT_CONFIRMED,

    /** Google answered that the subscription is no longer active (expired, refunded). */
    NOT_ACTIVE,

    /** The store account's subscription was bought for another Writeopia account. */
    OTHER_ACCOUNT,
}

/**
 * Shown right after signing in or signing up: asks the backend whether the user is premium. A
 * premium user goes on to the workspaces; the others are offered the subscription, the free
 * offline space, or signing out.
 */
class PaywallViewModel(
    private val authRepository: AuthRepository,
    private val authApi: AuthApi,
    private val billingApi: BillingApi,
    /** The languages of the device, most preferred first, such as "pt-BR": the server picks the currency from them. */
    private val languageTags: () -> List<String> = {
        LocaleList.current.localeList.map { it.toLanguageTag() }
    },
    /**
     * The subscription is paid with Stripe Checkout, opened in the browser (the desktop app). Not
     * on Android (Google Play only), nor on iOS (Apple's rules), nor on the web (the React app sells it).
     */
    sellsWithStripe: Boolean = false,
    /** Between two checks while the paywall waits for a payment made in the browser. */
    private val paymentCheckInterval: Long = PAYMENT_CHECK_INTERVAL_MS,
) : ViewModel() {

    private val _state = MutableStateFlow(PaywallState(canCheckout = sellsWithStripe))
    val state: StateFlow<PaywallState> = _state.asStateFlow()

    private var checkJob: Job? = null

    private var store: StoreBilling? = null
    private var product: StoreProduct? = null
    private var purchaseJob: Job? = null
    private var productJob: Job? = null
    private val storeJobs = mutableListOf<Job>()

    /** The prices from Stripe; null when they couldn't be read. */
    private lateinit var prices: Deferred<BillingPricesResponse?>

    /**
     * The currency of the price shown, the one Checkout asks to pay in: the one the server
     * suggests, or the one Checkout imposes (paid before in it). Null while the prices load, or
     * when they couldn't be read (Checkout then takes the default currency, and no price shows).
     */
    private var currency: String? = null
    private var checkoutJob: Job? = null
    private var paymentWaitJob: Job? = null

    init {
        check(requestedByUser = false)
        loadPrice()
    }

    /** The price in the currency of the user's country. Without it, the price line is hidden. */
    private fun loadPrice() {
        prices = viewModelScope.async {
            (billingApi.prices(languageTags()) as? ResultData.Complete)?.data
        }

        viewModelScope.launch {
            val prices = prices.await() ?: return@launch
            // A currency imposed by Checkout meanwhile stays.
            val currency = currency ?: prices.suggestedPrice()?.currency ?: return@launch
            showCurrency(currency, prices)
        }
    }

    /**
     * Sells the subscription through [store] (Google Play on Android) instead of pointing to
     * Stripe: its price replaces Stripe's, and the purchases the store has for this account that
     * the backend may lack (the app closed before confirming one) are sent. Called again with the
     * store of a new activity, it takes its place, and asks for the product again while there is
     * none.
     */
    fun attachStore(store: StoreBilling) {
        val first = this.store == null
        this.store = store
        if (!first) {
            loadProduct()
            return
        }

        _state.update { it.copy(sellsInStore = true, canCheckout = false, monthlyPrice = null) }

        loadProduct()

        // A pending payment that went through while the paywall is shown.
        storeJobs += viewModelScope.launch {
            store.updates.collect { purchase ->
                if (purchase.accountId == authRepository.getUser().id) confirm(purchase)
            }
        }

        storeJobs += viewModelScope.launch { sendStorePurchases(requestedByUser = false) }
    }

    /**
     * Asks the store for the subscription and its price while the paywall has none (Play wasn't
     * reachable, the product wasn't set up yet). Without it, Subscribe stays hidden.
     */
    private fun loadProduct() {
        val store = store ?: return
        if (product != null || productJob?.isActive == true) return

        productJob = viewModelScope.launch {
            val product = store.product()
            this@PaywallViewModel.product = product
            _state.update { it.copy(monthlyPrice = product?.formattedPrice, canSubscribe = product != null) }
        }.also { storeJobs += it }
    }

    /** Opens the store's purchase sheet, then has the backend confirm the purchase. */
    fun subscribe() {
        val store = store ?: return
        val product = product ?: return
        if (purchaseJob?.isActive == true) return

        _state.update { it.copy(purchasing = true, purchaseMessage = null, stillNotPremium = false) }

        purchaseJob = viewModelScope.launch {
            try {
                when (val result = store.purchase(product, accountId = authRepository.getUser().id)) {
                    is StorePurchaseResult.Purchased -> confirm(result.purchase)
                    StorePurchaseResult.Pending -> showPurchaseMessage(PurchaseMessage.PENDING)
                    StorePurchaseResult.Cancelled -> {}
                    StorePurchaseResult.AlreadyOwned -> sendStorePurchases(requestedByUser = true)
                    is StorePurchaseResult.Failed -> showPurchaseMessage(PurchaseMessage.FAILED)
                }
            } finally {
                _state.update { it.copy(purchasing = false) }
            }
        }
    }

    /**
     * Asks the backend for the Stripe Checkout page in the currency of the price shown and opens it
     * with [openUrl] (the browser); then waits for the payment ([waitForPayment]). Paying there
     * proves nothing here: only the backend, told by Stripe, makes the user premium. Clicking again
     * opens the same page, the backend keeping the one still open.
     */
    fun subscribeWithStripe(openUrl: (String) -> Unit) {
        if (!_state.value.canCheckout || checkoutJob?.isActive == true) return

        _state.update { it.copy(openingCheckout = true, checkoutFailed = false, stillNotPremium = false) }

        checkoutJob = viewModelScope.launch {
            try {
                // The currency of the price shown: wait for the prices rather than pay in another.
                val prices = prices.await()
                val chosen = currency ?: prices?.suggestedPrice()?.currency
                chosen?.let { showCurrency(it, prices) }

                var result = billingApi.checkout(chosen)
                val locked = (result as? ResultData.Error)?.exception as? CheckoutCurrencyLocked
                if (locked != null) {
                    // Paid before in another currency: the only one Stripe takes from this user.
                    showCurrency(locked.currency, prices)
                    result = billingApi.checkout(locked.currency)
                }

                when {
                    result is ResultData.Complete -> {
                        val opened = try {
                            openUrl(result.data)
                            true
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            // No browser to open it in.
                            println("checkout page not opened: ${e.message}")
                            false
                        }

                        if (opened) {
                            _state.update { it.copy(checkoutOpened = true) }
                            waitForPayment()
                        } else {
                            _state.update { it.copy(checkoutFailed = true) }
                        }
                    }

                    // Paid already, maybe from another device: the check lets the user through.
                    (result as? ResultData.Error)?.exception is CheckoutAlreadyPremium ->
                        check(requestedByUser = true)

                    else -> _state.update { it.copy(checkoutFailed = true) }
                }
            } finally {
                _state.update { it.copy(openingCheckout = false) }
            }
        }
    }

    /** Shows the price in [currency] and pays in it from now on. */
    private fun showCurrency(currency: String, prices: BillingPricesResponse?) {
        this.currency = currency
        val price = prices?.prices?.firstOrNull { it.currency == currency }
        // The store's price replaces Stripe's.
        _state.update { if (it.sellsInStore) it else it.copy(monthlyPrice = price?.formatted) }
    }

    /**
     * Asks the backend every [paymentCheckInterval] whether the user is premium yet, for
     * [PAYMENT_WAIT_MS] at most, and goes on as soon as Stripe's webhook has made them premium.
     * After that the paywall no longer says it goes on by itself: the person checks again.
     */
    private fun waitForPayment() {
        if (paymentWaitJob?.isActive == true) return

        paymentWaitJob = viewModelScope.launch {
            repeat((PAYMENT_WAIT_MS / paymentCheckInterval).toInt()) {
                delay(paymentCheckInterval)
                val subscription = (authApi.subscription() as? ResultData.Complete)?.data
                if (subscription?.premium == true) {
                    becamePremium()
                    return@launch
                }
            }
            _state.update { it.copy(checkoutOpened = false) }
        }
    }

    /**
     * Sends the backend the store's purchases made for this account. With [requestedByUser], says
     * so when the store account's subscription belongs to another Writeopia account.
     */
    private suspend fun sendStorePurchases(requestedByUser: Boolean) {
        val purchases = store?.purchases().orEmpty()
        val userId = authRepository.getUser().id
        val mine = purchases.filter { it.accountId == userId }

        mine.forEach { confirm(it) }

        if (requestedByUser && mine.isEmpty() && purchases.isNotEmpty()) {
            showPurchaseMessage(PurchaseMessage.OTHER_ACCOUNT)
        }
    }

    private suspend fun confirm(purchase: StorePurchase) {
        if (purchase.pending) {
            showPurchaseMessage(PurchaseMessage.PENDING)
            return
        }

        when (val result = billingApi.confirmGooglePlayPurchase(purchase.productId, purchase.purchaseToken)) {
            is ResultData.Complete -> {
                if (result.data.premium) {
                    becamePremium()
                } else {
                    // Google answered a subscription that is over (expired, refunded).
                    showPurchaseMessage(PurchaseMessage.NOT_ACTIVE)
                }
            }

            is ResultData.Error -> showPurchaseMessage(
                if (result.exception is GooglePlayPurchaseOwnedElsewhere) {
                    PurchaseMessage.OTHER_ACCOUNT
                } else {
                    PurchaseMessage.NOT_CONFIRMED
                }
            )

            else -> showPurchaseMessage(PurchaseMessage.NOT_CONFIRMED)
        }
    }

    private suspend fun becamePremium() {
        val user = authRepository.getUser()
        if (user.tier != Tier.PREMIUM) {
            authRepository.saveUser(user.copy(tier = Tier.PREMIUM), selected = true)
        }

        _state.update { it.copy(premium = true, answered = true, purchaseMessage = null) }
    }

    private fun showPurchaseMessage(message: PurchaseMessage) {
        _state.update { it.copy(purchaseMessage = message) }
    }

    /** "I've subscribed, check again". Also asks the store for the product again if it has none. */
    fun checkAgain() {
        loadProduct()
        check(requestedByUser = true)
    }

    private fun check(requestedByUser: Boolean) {
        if (checkJob?.isActive == true) return

        _state.update { it.copy(checking = true, failed = false, stillNotPremium = false) }

        checkJob = viewModelScope.launch {
            // The store may have a purchase the backend hasn't heard of yet.
            // What the person does now replaces an older failure to open the payment page.
            if (requestedByUser) _state.update { it.copy(checkoutFailed = false) }

            if (requestedByUser && store != null) {
                _state.update { it.copy(purchaseMessage = null) }
                sendStorePurchases(requestedByUser = true)
            }

            when (val result = authApi.subscription()) {
                is ResultData.Complete -> {
                    val subscription = result.data

                    if (subscription.premium) becamePremium()

                    _state.update {
                        // A purchase confirmed meanwhile made the user premium: that stays.
                        val premium = it.premium || subscription.premium
                        it.copy(
                            checking = false,
                            answered = true,
                            premium = premium,
                            stillNotPremium = requestedByUser && !premium && it.purchaseMessage == null,
                        )
                    }
                }

                else -> _state.update { it.copy(checking = false, failed = true) }
            }
        }
    }

    /**
     * Signs the online account out on this device, for the offline space or another account.
     */
    fun signOut(onFailed: () -> Unit = {}, onSignedOut: () -> Unit) {
        // A late answer of the check or of a purchase must not store anything for the account
        // leaving.
        checkJob?.cancel()
        purchaseJob?.cancel()
        checkoutJob?.cancel()
        paymentWaitJob?.cancel()
        storeJobs.forEach { it.cancel() }
        _state.update { it.copy(checking = false, signOutFailed = false) }

        viewModelScope.launch {
            authRepository.unselectAllWorkspaces()
            if (authRepository.logout() is ResultData.Complete) {
                onSignedOut()
            } else {
                _state.update { it.copy(signOutFailed = true) }
                onFailed()
            }
        }
    }

    companion object {
        const val PAYMENT_CHECK_INTERVAL_MS = 5_000L

        /** Long enough to type a card, short enough not to ask forever behind a forgotten window. */
        const val PAYMENT_WAIT_MS = 30 * 60_000L
    }
}
