package io.writeopia.auth.paywall

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.writeopia.auth.core.data.AuthApi
import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.billing.BillingApi
import io.writeopia.billing.CheckoutAlreadyPremium
import io.writeopia.billing.CheckoutCurrencyLocked
import io.writeopia.billing.GooglePlayPurchaseOwnedElsewhere
import io.writeopia.billing.store.StorePurchaseResult
import io.writeopia.sdk.models.user.Tier
import io.writeopia.sdk.models.user.WriteopiaUser
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.serialization.response.BillingPriceResponse
import io.writeopia.sdk.serialization.response.BillingPricesResponse
import io.writeopia.sdk.serialization.response.SubscriptionResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PaywallViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var authRepository: AuthRepository
    private lateinit var authApi: AuthApi
    private lateinit var billingApi: BillingApi

    private val user = WriteopiaUser(id = "user-1", email = "a@b.c", name = "A", tier = Tier.FREE)

    private fun subscription(premium: Boolean) = ResultData.Complete(
        SubscriptionResponse(
            premium = premium,
            tier = if (premium) "PREMIUM" else "FREE",
        )
    )

    private fun prices(suggested: String = "USD") = BillingPricesResponse(
        defaultCurrency = "USD",
        suggestedCurrency = suggested,
        prices = listOf(
            BillingPriceResponse("BRL", 2490, "R$ 24,90"),
            BillingPriceResponse("EUR", 500, "5,00 €"),
            BillingPriceResponse("USD", 500, "$5.00"),
        ),
    )

    private fun viewModel(languages: List<String> = listOf("en-US"), sellsWithStripe: Boolean = false) =
        PaywallViewModel(authRepository, authApi, billingApi, languageTags = { languages }, sellsWithStripe = sellsWithStripe)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        authRepository = mockk(relaxed = true)
        authApi = mockk(relaxed = true)
        billingApi = mockk(relaxed = true)
        coEvery { authRepository.getUser() } returns user
        coEvery { authRepository.logout() } returns ResultData.Complete(true)
        coEvery { billingApi.prices(any()) } returns ResultData.Complete(prices())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `a premium user goes on and is stored as premium`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = true)

        val viewModel = viewModel()
        advanceUntilIdle()

        assertTrue(viewModel.state.value.premium)
        coVerify { authRepository.saveUser(user.copy(tier = Tier.PREMIUM), true) }
    }

    @Test
    fun `a free user sees the paywall with the monthly price`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)

        val viewModel = viewModel()
        advanceUntilIdle()

        val state = viewModel.state.value
        assertFalse(state.premium)
        assertFalse(state.checking)
        assertFalse(state.stillNotPremium)
        assertEquals("$5.00", state.monthlyPrice)
    }

    @Test
    fun `the device languages are sent, and the price is the one the server wrote for the suggested currency`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        coEvery { billingApi.prices(listOf("pt-BR", "en-US")) } returns ResultData.Complete(prices("BRL"))
        coEvery { billingApi.prices(listOf("de-DE")) } returns ResultData.Complete(prices("EUR"))

        val brazil = viewModel(languages = listOf("pt-BR", "en-US"))
        val germany = viewModel(languages = listOf("de-DE"))
        advanceUntilIdle()

        assertEquals("R$ 24,90", brazil.state.value.monthlyPrice)
        assertEquals("5,00 €", germany.state.value.monthlyPrice)
        coVerify { billingApi.prices(listOf("pt-BR", "en-US")) }
    }

    @Test
    fun `without the prices the paywall still shows, without a price`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        coEvery { billingApi.prices(any()) } returns ResultData.Error(Exception("Stripe is down"))

        val viewModel = viewModel()
        advanceUntilIdle()

        assertTrue(viewModel.state.value.answered)
        assertFalse(viewModel.state.value.failed)
        assertEquals(null, viewModel.state.value.monthlyPrice)
    }

    @Test
    fun `a failed check never lets the user through`() = runTest {
        coEvery { authApi.subscription() } returns ResultData.Error(Exception("offline"))

        val viewModel = viewModel()
        advanceUntilIdle()

        assertTrue(viewModel.state.value.failed)
        assertFalse(viewModel.state.value.premium)
    }

    @Test
    fun `checking again tells when there is still no subscription, and goes on once there is`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        val viewModel = viewModel()
        advanceUntilIdle()

        viewModel.checkAgain()
        advanceUntilIdle()
        assertTrue(viewModel.state.value.stillNotPremium)

        coEvery { authApi.subscription() } returns subscription(premium = true)
        viewModel.checkAgain()
        advanceUntilIdle()
        assertTrue(viewModel.state.value.premium)
    }

    @Test
    fun `signing out logs the online account out`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        val viewModel = viewModel()
        advanceUntilIdle()

        var signedOut = false
        viewModel.signOut { signedOut = true }
        advanceUntilIdle()

        assertTrue(signedOut)
        coVerify { authRepository.logout() }
    }

    @Test
    fun `a failed sign out keeps the user on the paywall`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        coEvery { authRepository.logout() } returns ResultData.Error(Exception("disk"))
        val viewModel = viewModel()
        advanceUntilIdle()

        var signedOut = false
        var failed = false
        viewModel.signOut(onFailed = { failed = true }) { signedOut = true }
        advanceUntilIdle()

        assertFalse(signedOut)
        assertTrue(failed)
        assertTrue(viewModel.state.value.signOutFailed)
    }

    @Test
    fun `a check answering after the sign out stores nothing`() = runTest {
        coEvery { authApi.subscription() } coAnswers {
            delay(1_000)
            subscription(premium = true)
        }
        val viewModel = viewModel()
        runCurrent()

        viewModel.signOut {}
        advanceUntilIdle()

        assertFalse(viewModel.state.value.premium)
        coVerify(exactly = 0) { authRepository.saveUser(any(), any()) }
    }

    // Google Play (Android): the subscription is bought in the store, and the backend confirms it.

    private fun storeViewModel(store: FakeStoreBilling): PaywallViewModel =
        viewModel().also { it.attachStore(store) }

    @Test
    fun `with a store the price is the store's, never Stripe's`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)

        val viewModel = storeViewModel(FakeStoreBilling())
        advanceUntilIdle()

        assertEquals("R$ 19,90", viewModel.state.value.monthlyPrice)
        assertTrue(viewModel.state.value.canSubscribe)
        assertTrue(viewModel.state.value.sellsInStore)
    }

    @Test
    fun `a store that can't sell the subscription shows no price and no purchase`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)

        val viewModel = storeViewModel(FakeStoreBilling(product = null))
        advanceUntilIdle()

        assertEquals(null, viewModel.state.value.monthlyPrice)
        assertFalse(viewModel.state.value.canSubscribe)
    }

    @Test
    fun `a purchase is bought for the user and confirmed by the backend`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        coEvery { billingApi.confirmGooglePlayPurchase(any(), any()) } returns subscription(premium = true)
        val store = FakeStoreBilling()
        val viewModel = storeViewModel(store)
        advanceUntilIdle()

        viewModel.subscribe()
        advanceUntilIdle()

        assertEquals(listOf("user-1"), store.purchasedFor)
        coVerify { billingApi.confirmGooglePlayPurchase("writeopia_premium", "token-new") }
        assertTrue(viewModel.state.value.premium)
        assertFalse(viewModel.state.value.purchasing)
        coVerify { authRepository.saveUser(user.copy(tier = Tier.PREMIUM), true) }
    }

    @Test
    fun `a purchase the backend can't confirm keeps the paywall and says so`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        coEvery { billingApi.confirmGooglePlayPurchase(any(), any()) } returns ResultData.Error(Exception("503"))
        val viewModel = storeViewModel(FakeStoreBilling())
        advanceUntilIdle()

        viewModel.subscribe()
        advanceUntilIdle()

        assertFalse(viewModel.state.value.premium)
        assertEquals(PurchaseMessage.NOT_CONFIRMED, viewModel.state.value.purchaseMessage)
    }

    @Test
    fun `cancelling the sheet says nothing`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        val viewModel = storeViewModel(FakeStoreBilling(purchaseResult = { StorePurchaseResult.Cancelled }))
        advanceUntilIdle()

        viewModel.subscribe()
        advanceUntilIdle()

        assertEquals(null, viewModel.state.value.purchaseMessage)
        assertFalse(viewModel.state.value.purchasing)
        coVerify(exactly = 0) { billingApi.confirmGooglePlayPurchase(any(), any()) }
    }

    @Test
    fun `a pending payment waits, and the user goes on once the store delivers it`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        coEvery { billingApi.confirmGooglePlayPurchase(any(), any()) } returns subscription(premium = true)
        val store = FakeStoreBilling(purchaseResult = { StorePurchaseResult.Pending })
        val viewModel = storeViewModel(store)
        advanceUntilIdle()

        viewModel.subscribe()
        advanceUntilIdle()
        assertEquals(PurchaseMessage.PENDING, viewModel.state.value.purchaseMessage)

        store.updates.emit(FakeStoreBilling.purchase(token = "token-paid", accountId = "user-1"))
        advanceUntilIdle()

        coVerify { billingApi.confirmGooglePlayPurchase("writeopia_premium", "token-paid") }
        assertTrue(viewModel.state.value.premium)
    }

    @Test
    fun `a delivered purchase of another account is not sent`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        val store = FakeStoreBilling()
        val viewModel = storeViewModel(store)
        advanceUntilIdle()

        store.updates.emit(FakeStoreBilling.purchase(token = "token-other", accountId = "user-2"))
        advanceUntilIdle()

        coVerify(exactly = 0) { billingApi.confirmGooglePlayPurchase(any(), any()) }
        assertFalse(viewModel.state.value.premium)
    }

    @Test
    fun `the store's purchases of this account are sent when the paywall opens`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        coEvery { billingApi.confirmGooglePlayPurchase(any(), any()) } returns subscription(premium = true)
        val store = FakeStoreBilling(
            owned = listOf(
                FakeStoreBilling.purchase(token = "token-mine", accountId = "user-1"),
                FakeStoreBilling.purchase(token = "token-other", accountId = "user-2"),
            )
        )

        val viewModel = storeViewModel(store)
        advanceUntilIdle()

        coVerify { billingApi.confirmGooglePlayPurchase("writeopia_premium", "token-mine") }
        coVerify(exactly = 0) { billingApi.confirmGooglePlayPurchase(any(), "token-other") }
        assertTrue(viewModel.state.value.premium)
    }

    @Test
    fun `a store account subscribed for another Writeopia account is told so`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        val store = FakeStoreBilling(
            purchaseResult = { StorePurchaseResult.AlreadyOwned },
            owned = listOf(FakeStoreBilling.purchase(token = "token-other", accountId = "user-2")),
        )
        val viewModel = storeViewModel(store)
        advanceUntilIdle()
        assertEquals(null, viewModel.state.value.purchaseMessage)

        viewModel.subscribe()
        advanceUntilIdle()

        assertEquals(PurchaseMessage.OTHER_ACCOUNT, viewModel.state.value.purchaseMessage)
        assertFalse(viewModel.state.value.premium)
    }

    @Test
    fun `the backend refusing a purchase of another account is told so`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        coEvery { billingApi.confirmGooglePlayPurchase(any(), any()) } returns
            ResultData.Error(GooglePlayPurchaseOwnedElsewhere())
        val viewModel = storeViewModel(FakeStoreBilling())
        advanceUntilIdle()

        viewModel.subscribe()
        advanceUntilIdle()

        assertEquals(PurchaseMessage.OTHER_ACCOUNT, viewModel.state.value.purchaseMessage)
    }

    @Test
    fun `checking again sends the store's purchases first`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        coEvery { billingApi.confirmGooglePlayPurchase(any(), any()) } returns ResultData.Error(Exception("offline"))
        val store = FakeStoreBilling()
        val viewModel = storeViewModel(store)
        advanceUntilIdle()

        store.owned = listOf(FakeStoreBilling.purchase(token = "token-mine", accountId = "user-1"))
        coEvery { billingApi.confirmGooglePlayPurchase(any(), any()) } returns subscription(premium = true)
        viewModel.checkAgain()
        advanceUntilIdle()

        assertTrue(viewModel.state.value.premium)
    }

    @Test
    fun `a slow check answering not premium doesn't undo a confirmed purchase`() = runTest {
        coEvery { authApi.subscription() } coAnswers {
            delay(1_000)
            subscription(premium = false)
        }
        coEvery { billingApi.confirmGooglePlayPurchase(any(), any()) } returns subscription(premium = true)
        val viewModel = storeViewModel(
            FakeStoreBilling(owned = listOf(FakeStoreBilling.purchase(token = "t", accountId = "user-1")))
        )

        advanceUntilIdle()

        assertTrue(viewModel.state.value.premium)
    }

    @Test
    fun `checking again asks the store for the product it couldn't sell before`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        val store = FakeStoreBilling(product = null)
        val viewModel = storeViewModel(store)
        advanceUntilIdle()
        assertFalse(viewModel.state.value.canSubscribe)

        viewModel.checkAgain()
        advanceUntilIdle()
        assertFalse(viewModel.state.value.canSubscribe)

        store.product = FakeStoreBilling().product
        viewModel.checkAgain()
        advanceUntilIdle()

        assertTrue(viewModel.state.value.canSubscribe)
        assertEquals("R$ 19,90", viewModel.state.value.monthlyPrice)

        // Once there is one, it isn't asked again.
        val calls = store.productCalls
        viewModel.checkAgain()
        advanceUntilIdle()
        assertEquals(calls, store.productCalls)
    }

    @Test
    fun `a store attached again asks for the product while there is none`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        val viewModel = storeViewModel(FakeStoreBilling(product = null))
        advanceUntilIdle()

        viewModel.attachStore(FakeStoreBilling())
        advanceUntilIdle()

        assertTrue(viewModel.state.value.canSubscribe)
    }

    @Test
    fun `a subscription Google says is over is told apart from one not confirmed`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        coEvery { billingApi.confirmGooglePlayPurchase(any(), any()) } returns subscription(premium = false)
        val viewModel = storeViewModel(FakeStoreBilling())
        advanceUntilIdle()

        viewModel.subscribe()
        advanceUntilIdle()

        assertEquals(PurchaseMessage.NOT_ACTIVE, viewModel.state.value.purchaseMessage)
    }

    @Test
    fun `signing out while a purchase is confirmed shows nothing about it`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        coEvery { billingApi.confirmGooglePlayPurchase(any(), any()) } coAnswers {
            delay(1_000)
            subscription(premium = true)
        }
        val viewModel = storeViewModel(FakeStoreBilling())
        advanceUntilIdle()

        viewModel.subscribe()
        runCurrent()
        viewModel.signOut {}
        advanceUntilIdle()

        assertEquals(null, viewModel.state.value.purchaseMessage)
        assertFalse(viewModel.state.value.premium)
    }

    @Test
    fun `without Stripe the paywall offers no checkout`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)

        val viewModel = viewModel()
        advanceUntilIdle()
        viewModel.subscribeWithStripe { error("must not open") }
        advanceUntilIdle()

        assertFalse(viewModel.state.value.canCheckout)
        coVerify(exactly = 0) { billingApi.checkout(any()) }
    }

    @Test
    fun `checkout opens the Stripe page in the currency shown, then goes on once the payment is in`() = runTest {
        coEvery { billingApi.prices(any()) } returns ResultData.Complete(prices("BRL"))
        coEvery { billingApi.checkout("BRL") } returns ResultData.Complete("https://checkout.stripe.com/cs_1")
        coEvery { authApi.subscription() } returnsMany listOf(
            subscription(premium = false), // the first check
            subscription(premium = false), // waiting: not paid yet
            subscription(premium = true), // paid
        )
        val opened = mutableListOf<String>()

        val viewModel = viewModel(languages = listOf("pt-BR"), sellsWithStripe = true)
        advanceUntilIdle()
        assertTrue(viewModel.state.value.canCheckout)

        viewModel.subscribeWithStripe { opened += it }
        runCurrent()

        assertEquals(listOf("https://checkout.stripe.com/cs_1"), opened)
        assertTrue(viewModel.state.value.checkoutOpened)
        assertFalse(viewModel.state.value.premium)

        advanceUntilIdle()

        assertTrue(viewModel.state.value.premium)
        coVerify { authRepository.saveUser(user.copy(tier = Tier.PREMIUM), true) }
    }

    @Test
    fun `a user who paid before in another currency pays in it, and sees its price`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        coEvery { billingApi.checkout("USD") } returns ResultData.Error(CheckoutCurrencyLocked("EUR"))
        coEvery { billingApi.checkout("EUR") } returns ResultData.Complete("https://checkout.stripe.com/cs_eur")
        val opened = mutableListOf<String>()

        val viewModel = viewModel(sellsWithStripe = true)
        advanceUntilIdle()
        viewModel.subscribeWithStripe { opened += it }
        runCurrent()

        assertEquals(listOf("https://checkout.stripe.com/cs_eur"), opened)
        assertEquals("5,00 €", viewModel.state.value.monthlyPrice)
    }

    @Test
    fun `an account already premium at checkout is let through by the check`() = runTest {
        coEvery { billingApi.checkout(any()) } returns ResultData.Error(CheckoutAlreadyPremium())
        coEvery { authApi.subscription() } returnsMany listOf(subscription(premium = false), subscription(premium = true))

        val viewModel = viewModel(sellsWithStripe = true)
        advanceUntilIdle()
        viewModel.subscribeWithStripe { error("must not open") }
        advanceUntilIdle()

        assertTrue(viewModel.state.value.premium)
    }

    @Test
    fun `a checkout that fails says so and opens nothing`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        coEvery { billingApi.checkout(any()) } returns ResultData.Error(Exception("down"))

        val viewModel = viewModel(sellsWithStripe = true)
        advanceUntilIdle()
        viewModel.subscribeWithStripe { error("must not open") }
        advanceUntilIdle()

        assertTrue(viewModel.state.value.checkoutFailed)
        assertFalse(viewModel.state.value.checkoutOpened)
        assertFalse(viewModel.state.value.openingCheckout)
    }

    @Test
    fun `waiting for the payment stops after a while, and on sign out`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        coEvery { billingApi.checkout(any()) } returns ResultData.Complete("https://checkout.stripe.com/cs_1")

        val viewModel = viewModel(sellsWithStripe = true)
        advanceUntilIdle()
        viewModel.subscribeWithStripe { }
        advanceUntilIdle()

        val checks = 1 + (PaywallViewModel.PAYMENT_WAIT_MS / PaywallViewModel.PAYMENT_CHECK_INTERVAL_MS).toInt()
        coVerify(exactly = checks) { authApi.subscription() }
        assertFalse(viewModel.state.value.premium)
        // It no longer says it goes on by itself.
        assertFalse(viewModel.state.value.checkoutOpened)

        // Again, then signing out: nothing more is asked.
        viewModel.subscribeWithStripe { }
        runCurrent()
        viewModel.signOut { }
        advanceUntilIdle()
        coVerify(exactly = checks) { authApi.subscription() }
    }

    @Test
    fun `with a store, Stripe is never offered`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)

        val viewModel = viewModel(sellsWithStripe = true)
        viewModel.attachStore(FakeStoreBilling())
        advanceUntilIdle()

        assertFalse(viewModel.state.value.canCheckout)
    }

    @Test
    fun `a browser that can't open the page says so, and nothing is awaited`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        coEvery { billingApi.checkout(any()) } returns ResultData.Complete("https://checkout.stripe.com/cs_1")

        val viewModel = viewModel(sellsWithStripe = true)
        advanceUntilIdle()
        viewModel.subscribeWithStripe { throw UnsupportedOperationException("no browser") }
        advanceUntilIdle()

        assertTrue(viewModel.state.value.checkoutFailed)
        assertFalse(viewModel.state.value.checkoutOpened)
        assertFalse(viewModel.state.value.openingCheckout)
        coVerify(exactly = 1) { authApi.subscription() }
    }

    @Test
    fun `checking again replaces the checkout failure with its own answer`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        coEvery { billingApi.checkout(any()) } returns ResultData.Error(Exception("down"))

        val viewModel = viewModel(sellsWithStripe = true)
        advanceUntilIdle()
        viewModel.subscribeWithStripe { }
        advanceUntilIdle()
        assertTrue(viewModel.state.value.checkoutFailed)

        viewModel.checkAgain()
        advanceUntilIdle()

        assertFalse(viewModel.state.value.checkoutFailed)
        assertTrue(viewModel.state.value.stillNotPremium)
    }

    @Test
    fun `a checkout before the prices arrive waits for them and pays in the currency shown`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        coEvery { billingApi.prices(any()) } coAnswers {
            delay(10_000)
            ResultData.Complete(prices("BRL"))
        }
        coEvery { billingApi.checkout("BRL") } returns ResultData.Complete("https://checkout.stripe.com/cs_brl")
        val opened = mutableListOf<String>()

        val viewModel = viewModel(languages = listOf("pt-BR"), sellsWithStripe = true)
        runCurrent()
        viewModel.subscribeWithStripe { opened += it }
        runCurrent()
        assertTrue(opened.isEmpty())

        advanceTimeBy(10_001)

        assertEquals(listOf("https://checkout.stripe.com/cs_brl"), opened)
        assertEquals("R$ 24,90", viewModel.state.value.monthlyPrice)
        coVerify(exactly = 0) { billingApi.checkout(null) }
    }

    @Test
    fun `without the prices checkout takes the default currency and shows no price`() = runTest {
        coEvery { authApi.subscription() } returns subscription(premium = false)
        coEvery { billingApi.prices(any()) } returns ResultData.Error(Exception("Stripe is down"))
        coEvery { billingApi.checkout(null) } returns ResultData.Complete("https://checkout.stripe.com/cs_1")
        val opened = mutableListOf<String>()

        val viewModel = viewModel(sellsWithStripe = true)
        advanceUntilIdle()
        viewModel.subscribeWithStripe { opened += it }
        runCurrent()

        assertEquals(listOf("https://checkout.stripe.com/cs_1"), opened)
        assertEquals(null, viewModel.state.value.monthlyPrice)
    }
}
