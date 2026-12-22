package io.writeopia.api.core.billing

import io.writeopia.api.core.billing.stripe.StripeEvent
import io.writeopia.api.core.billing.stripe.StripeInvoice
import io.writeopia.sql.WriteopiaDbBackend
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BillingServiceTest {

    private lateinit var db: WriteopiaDbBackend
    private lateinit var stripe: FakeStripeGateway
    private lateinit var service: BillingService
    private var eventCount = 0

    @BeforeTest
    fun setUp() {
        db = configureTestPersistence()
        stripe = FakeStripeGateway()
        service = BillingService(db, stripe)
    }

    @Test
    fun `checkout creates the Stripe customer once and links it to the user`() {
        val userId = db.insertTestUser()

        val first = service.checkout(userId)
        val second = service.checkout(userId)

        val customerId = db.billingCustomerQueries.selectByUserId(userId).executeAsOne().stripe_customer_id
        assertEquals(BillingService.CheckoutResult.Redirect("https://checkout.stripe.com/c/pay/cs_1_$customerId"), first)
        // The open page is reused: two clicks never give two pages that could both be paid.
        assertEquals(first, second)
        assertEquals(1, stripe.sessions.size)
        assertEquals(mapOf(userId to customerId), stripe.customers)
    }

    @Test
    fun `checkout refuses a premium user and an unknown one`() {
        val premium = db.insertTestUser(accountType = "PREMIUM")

        assertEquals(BillingService.CheckoutResult.AlreadyPremium, service.checkout(premium))
        assertEquals(BillingService.CheckoutResult.UnknownUser, service.checkout("nobody"))
    }

    @Test
    fun `checkout charges the chosen currency, or the default one`() {
        val brazilian = db.insertTestUser()
        val other = db.insertTestUser()

        service.checkout(brazilian, "brl")
        service.checkout(other)

        assertEquals("BRL", stripe.checkoutCurrencies[customerIdOf(brazilian)])
        assertEquals("USD", stripe.checkoutCurrencies[customerIdOf(other)])
    }

    @Test
    fun `checkout refuses a currency the price is not sold in`() {
        val userId = db.insertTestUser()

        assertEquals(BillingService.CheckoutResult.UnsupportedCurrency, service.checkout(userId, "JPY"))
        assertNull(db.billingCustomerQueries.selectByUserId(userId).executeAsOneOrNull())
    }

    @Test
    fun `a user who paid before stays in the currency they paid in`() {
        val (userId, customerId) = userAtCheckout()
        stripe.customerCurrencies[customerId] = "BRL"

        assertEquals(BillingService.CheckoutResult.CurrencyLocked("BRL"), service.checkout(userId, "USD"))
        assertTrue(service.checkout(userId, "BRL") is BillingService.CheckoutResult.Redirect)
    }

    @Test
    fun `the prices come from Stripe and are kept for a while`() {
        var now = 1_000_000L
        val cached = BillingService(db, stripe, clock = { now }, pricesTtlMs = 60_000)

        assertEquals(stripe.price, cached.prices())
        now += 59_000
        cached.prices()
        assertEquals(1, stripe.priceCalls)

        now += 2_000
        cached.prices()
        assertEquals(2, stripe.priceCalls)
    }

    @Test
    fun `when Stripe is down the last prices read are answered`() {
        var now = 1_000_000L
        val cached = BillingService(db, stripe, clock = { now }, pricesTtlMs = 60_000)
        val read = cached.prices()

        stripe.failPrice = true
        now += 120_000

        assertEquals(read, cached.prices())
        assertFailsWith<IllegalStateException> {
            BillingService(db, stripe, clock = { now }).prices()
        }
    }

    @Test
    fun `the portal needs a Stripe customer`() {
        val userId = db.insertTestUser()
        assertNull(service.portal(userId))

        service.checkout(userId)
        val customerId = db.billingCustomerQueries.selectByUserId(userId).executeAsOne().stripe_customer_id

        assertEquals("https://billing.stripe.com/p/session/$customerId", service.portal(userId))
    }

    @Test
    fun `a completed checkout makes the user premium`() {
        val (userId, customerId) = userAtCheckout()
        stripe.putSubscription("sub_a", customerId, "active")

        service.handle(checkoutCompleted("sub_a", customerId, userId))

        assertEquals("PREMIUM", db.accountTypeOf(userId))
        val customer = db.billingCustomerQueries.selectByUserId(userId).executeAsOne()
        assertEquals("sub_a", customer.stripe_subscription_id)
        assertEquals("active", customer.status)
        assertEquals(1_800_000_000L, customer.current_period_end)
        assertTrue(customer.premium_granted)
    }

    @Test
    fun `a checkout links a customer billing did not create`() {
        val userId = db.insertTestUser()
        stripe.putSubscription("sub_b", "cus_made_elsewhere", "active")

        service.handle(checkoutCompleted("sub_b", "cus_made_elsewhere", userId))

        assertEquals("PREMIUM", db.accountTypeOf(userId))
        assertEquals(
            "cus_made_elsewhere",
            db.billingCustomerQueries.selectByUserId(userId).executeAsOne().stripe_customer_id,
        )
    }

    @Test
    fun `each subscription status gives the right tier`() {
        val expected = mapOf(
            "active" to "PREMIUM",
            "trialing" to "PREMIUM",
            "past_due" to "PREMIUM",
            "canceled" to "FREE",
            "unpaid" to "FREE",
            "incomplete" to "FREE",
            "incomplete_expired" to "FREE",
            "paused" to "FREE",
        )

        expected.forEach { (status, tier) ->
            val (userId, customerId) = userAtCheckout()
            stripe.putSubscription("sub_$status", customerId, "active")
            service.handle(subscriptionEvent("customer.subscription.created", "sub_$status", customerId))

            stripe.putSubscription("sub_$status", customerId, status)
            service.handle(subscriptionEvent("customer.subscription.updated", "sub_$status", customerId))

            assertEquals(tier, db.accountTypeOf(userId), "status $status")
        }
    }

    @Test
    fun `a cancelled subscription makes the user free again`() {
        val (userId, customerId) = userAtCheckout()
        stripe.putSubscription("sub_c", customerId, "active")
        service.handle(subscriptionEvent("customer.subscription.created", "sub_c", customerId))

        stripe.putSubscription("sub_c", customerId, "canceled")
        service.handle(subscriptionEvent("customer.subscription.deleted", "sub_c", customerId))

        assertEquals("FREE", db.accountTypeOf(userId))
        assertFalse(db.billingCustomerQueries.selectByUserId(userId).executeAsOne().premium_granted)
    }

    @Test
    fun `a user made premium by hand stays premium when the subscription ends`() {
        val (userId, customerId) = userAtCheckout()
        db.userEntityQueries.updateAccountType("PREMIUM", userId)

        stripe.putSubscription("sub_d", customerId, "active")
        service.handle(subscriptionEvent("customer.subscription.created", "sub_d", customerId))
        stripe.putSubscription("sub_d", customerId, "canceled")
        service.handle(subscriptionEvent("customer.subscription.deleted", "sub_d", customerId))

        assertEquals("PREMIUM", db.accountTypeOf(userId))
    }

    @Test
    fun `the end of an old subscription does not end the current one`() {
        val (userId, customerId) = userAtCheckout()
        stripe.putSubscription("sub_new", customerId, "active")
        service.handle(subscriptionEvent("customer.subscription.created", "sub_new", customerId))

        stripe.putSubscription("sub_old", customerId, "canceled")
        service.handle(subscriptionEvent("customer.subscription.deleted", "sub_old", customerId))

        assertEquals("PREMIUM", db.accountTypeOf(userId))
        assertEquals("sub_new", db.billingCustomerQueries.selectByUserId(userId).executeAsOne().stripe_subscription_id)
    }

    @Test
    fun `the state comes from Stripe, not from the order of the events`() {
        val (userId, customerId) = userAtCheckout()
        // The subscription is already canceled when the late "created" event arrives.
        stripe.putSubscription("sub_e", customerId, "canceled")

        service.handle(subscriptionEvent("customer.subscription.created", "sub_e", customerId))

        assertEquals("FREE", db.accountTypeOf(userId))
    }

    @Test
    fun `an event already handled is skipped`() {
        val (_, customerId) = userAtCheckout()
        stripe.putSubscription("sub_f", customerId, "active")
        val event = subscriptionEvent("customer.subscription.updated", "sub_f", customerId)
        val before = stripe.listCalls

        service.handle(event)
        service.handle(event)

        assertEquals(before + 1, stripe.listCalls)
    }

    @Test
    fun `an event that fails is not marked handled, so its retry is applied`() {
        val (userId, customerId) = userAtCheckout()
        stripe.putSubscription("sub_g", customerId, "active")
        val event = subscriptionEvent("customer.subscription.created", "sub_g", customerId)

        stripe.failList = true
        assertFailsWith<IllegalStateException> { service.handle(event) }
        assertEquals("FREE", db.accountTypeOf(userId))

        stripe.failList = false
        service.handle(event)
        assertEquals("PREMIUM", db.accountTypeOf(userId))
    }

    @Test
    fun `events for unknown customers and other types change nothing`() {
        stripe.putSubscription("sub_h", "cus_unknown", "active")
        service.handle(subscriptionEvent("customer.subscription.created", "sub_h", "cus_unknown"))

        service.handle(StripeEvent(nextEventId(), "invoice.paid", "sub_h", "cus_unknown", null))
        service.handle(StripeEvent(nextEventId(), "checkout.session.completed", null, "cus_unknown", null))

        assertNull(db.billingCustomerQueries.selectByCustomerId("cus_unknown").executeAsOneOrNull())
        assertEquals(0, stripe.listCalls)
    }

    @Test
    fun `a user who subscribed twice stays premium when one of the two ends`() {
        val (userId, customerId) = userAtCheckout()
        stripe.putSubscription("sub_a2", customerId, "active")
        stripe.putSubscription("sub_b2", customerId, "active")
        service.handle(subscriptionEvent("customer.subscription.created", "sub_b2", customerId))

        stripe.putSubscription("sub_b2", customerId, "canceled")
        service.handle(subscriptionEvent("customer.subscription.deleted", "sub_b2", customerId))

        assertEquals("PREMIUM", db.accountTypeOf(userId))
        assertEquals("sub_a2", customerIdRow(userId).stripe_subscription_id)

        stripe.putSubscription("sub_a2", customerId, "canceled")
        service.handle(subscriptionEvent("customer.subscription.deleted", "sub_a2", customerId))
        assertEquals("FREE", db.accountTypeOf(userId))
    }

    @Test
    fun `a paid checkout blocks a second one before its webhook arrives`() {
        val (userId, customerId) = userAtCheckout()
        stripe.putSubscription("sub_paid", customerId, "active")

        assertEquals(BillingService.CheckoutResult.AlreadyPremium, service.checkout(userId))
        assertEquals(1, stripe.sessions.size)
    }

    @Test
    fun `a pending payment is settled in the portal, not with a second subscription`() {
        val (userId, customerId) = userAtCheckout()
        stripe.putSubscription("sub_pending", customerId, "incomplete")

        assertEquals(
            BillingService.CheckoutResult.Redirect("https://billing.stripe.com/p/session/$customerId"),
            service.checkout(userId),
        )
        assertEquals(1, stripe.sessions.size)
    }

    @Test
    fun `an open page made with older settings is closed and made again`() {
        val (userId, _) = userAtCheckout()
        val old = customerIdRow(userId).checkout_session_id!!
        stripe.sessions[old] = stripe.sessions.getValue(old).copy(version = null)

        val again = service.checkout(userId)

        assertEquals(listOf(old), stripe.expiredSessions)
        val made = stripe.sessions.keys.last()
        assertEquals(BillingService.CheckoutResult.Redirect("https://checkout.stripe.com/c/pay/$made"), again)
        assertEquals(made, customerIdRow(userId).checkout_session_id)
    }

    @Test
    fun `a checkout in another currency closes the open page first`() {
        val (userId, _) = userAtCheckout()
        val first = customerIdRow(userId).checkout_session_id!!

        val second = service.checkout(userId, "EUR")

        assertEquals(listOf(first), stripe.expiredSessions)
        assertTrue(second is BillingService.CheckoutResult.Redirect)
        assertEquals(stripe.sessions.keys.last(), customerIdRow(userId).checkout_session_id)
    }

    @Test
    fun `a customer made while the account deletion runs is deleted, and no page is made`() {
        val userId = db.insertTestUser()
        // The deletion is asked, and billing's leg found nothing, while Stripe made the customer.
        stripe.onCreateCustomer = { db.userEntityQueries.setStatusPendingDeletion(userId) }

        assertEquals(BillingService.CheckoutResult.UnknownUser, service.checkout(userId))

        assertEquals(listOf(stripe.customers.getValue(userId)), stripe.deletedCustomers)
        assertNull(db.billingCustomerQueries.selectByUserId(userId).executeAsOneOrNull())
        assertTrue(stripe.sessions.isEmpty())
    }

    @Test
    fun `two events of one customer take turns, so the later state wins`() {
        val (userId, customerId) = userAtCheckout()
        stripe.putSubscription("sub_race", customerId, "active")

        // The first handler read "active" and is held before writing it...
        val firstRead = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        stripe.afterList = {
            stripe.afterList = {}
            firstRead.countDown()
            release.await()
        }
        val first = Thread { service.handle(subscriptionEvent("customer.subscription.created", "sub_race", customerId)) }
        first.start()
        firstRead.await()

        // ...when the cancellation arrives: its handler must wait for the first one, then read "canceled".
        stripe.putSubscription("sub_race", customerId, "canceled")
        val second = Thread { service.handle(subscriptionEvent("customer.subscription.deleted", "sub_race", customerId)) }
        second.start()
        Thread.sleep(300)
        assertTrue(second.isAlive, "the second handler must wait for the lock of the first")

        release.countDown()
        first.join(5_000)
        second.join(5_000)

        assertEquals("FREE", db.accountTypeOf(userId))
        assertEquals("canceled", customerIdRow(userId).status)
    }

    private fun customerIdRow(userId: String) = db.billingCustomerQueries.selectByUserId(userId).executeAsOne()

    @Test
    fun `cancelling stops the renewal and keeps premium until the period ends`() {
        val (userId, customerId) = userAtCheckout()
        stripe.putSubscription("sub_c", customerId, "active")
        service.handle(subscriptionEvent("customer.subscription.created", "sub_c", customerId))

        assertEquals(
            BillingService.SubscriptionState("stripe", renews = true, periodEndMs = 1_800_000_000_000L),
            service.subscription(userId),
        )

        val cancelled = service.cancelSubscription(userId)

        val expected = BillingService.SubscriptionState("stripe", renews = false, periodEndMs = 1_800_000_000_000L)
        assertEquals(expected, cancelled)
        assertEquals(expected, service.subscription(userId))
        assertEquals(listOf("sub_c"), stripe.cancelledAtPeriodEnd)
        // Stripe still says active: premium stays until it ends the subscription.
        service.handle(subscriptionEvent("customer.subscription.updated", "sub_c", customerId))
        assertEquals("PREMIUM", db.accountTypeOf(userId))

        // Asking again changes nothing in Stripe.
        assertEquals(expected, service.cancelSubscription(userId))
        assertEquals(listOf("sub_c"), stripe.cancelledAtPeriodEnd)
    }

    @Test
    fun `cancel stays offered while any paying subscription renews, and cancels only those`() {
        val (userId, customerId) = userAtCheckout()
        stripe.putSubscription("sub_old", customerId, "active")
        stripe.putSubscription("sub_new", customerId, "active")
        // The newer one was cancelled before (say the other update failed); the older still renews.
        stripe.subscriptions["sub_new"] = stripe.subscriptions.getValue("sub_new").copy(cancelAt = 1_800_000_000L)

        assertEquals(BillingService.SubscriptionState("stripe", renews = true, periodEndMs = 1_800_000_000_000L), service.subscription(userId))

        val cancelled = service.cancelSubscription(userId)

        assertEquals(BillingService.SubscriptionState("stripe", renews = false, periodEndMs = 1_800_000_000_000L), cancelled)
        assertEquals(listOf("sub_old"), stripe.cancelledAtPeriodEnd)
    }

    @Test
    fun `a cancellation set after the current period still renews, so it is cancelled at the period end`() {
        val (userId, customerId) = userAtCheckout()
        stripe.putSubscription("sub_later", customerId, "active")
        // Ends two months after the current period: Stripe charges it again before then.
        stripe.subscriptions["sub_later"] = stripe.subscriptions.getValue("sub_later").copy(cancelAt = 1_805_000_000L)

        assertTrue(service.subscription(userId).renews)

        val cancelled = service.cancelSubscription(userId)

        assertEquals(listOf("sub_later"), stripe.cancelledAtPeriodEnd)
        assertEquals(BillingService.SubscriptionState("stripe", renews = false, periodEndMs = 1_800_000_000_000L), cancelled)
    }

    @Test
    fun `there is nothing to cancel without a paying Stripe subscription`() {
        val free = db.insertTestUser()
        assertNull(service.cancelSubscription(free))
        assertEquals(BillingService.SubscriptionState.NONE, service.subscription(free))

        val (ended, customerId) = userAtCheckout()
        stripe.putSubscription("sub_old", customerId, "canceled")
        assertNull(service.cancelSubscription(ended))
        assertEquals(BillingService.SubscriptionState.NONE, service.subscription(ended))
        assertTrue(stripe.cancelledAtPeriodEnd.isEmpty())
    }

    @Test
    fun `a Google Play subscription is reported, not cancelled here`() {
        val userId = db.insertTestUser()
        val expiry = System.currentTimeMillis() + 86_400_000L
        db.googlePlaySubscriptionQueries.upsert("token-1", userId, "premium", "SUBSCRIPTION_STATE_ACTIVE", expiry, 1L, 1L)

        assertEquals(BillingService.SubscriptionState("google_play", renews = true, periodEndMs = expiry), service.subscription(userId))
        assertNull(service.cancelSubscription(userId))

        db.googlePlaySubscriptionQueries.upsert("token-1", userId, "premium", "SUBSCRIPTION_STATE_CANCELED", expiry, 2L, 2L)
        assertEquals(BillingService.SubscriptionState("google_play", renews = false, periodEndMs = expiry), service.subscription(userId))
    }

    @Test
    fun `of a Stripe and a Google Play subscription, the one that renews is reported`() {
        val (userId, customerId) = userAtCheckout()
        val expiry = System.currentTimeMillis() + 86_400_000L
        stripe.putSubscription("sub_both", customerId, "active")
        db.googlePlaySubscriptionQueries.upsert("token-both", userId, "premium", "SUBSCRIPTION_STATE_ACTIVE", expiry, 1L, 1L)
        assertEquals("stripe", service.subscription(userId).source)

        service.cancelSubscription(userId)
        assertEquals(BillingService.SubscriptionState("google_play", renews = true, periodEndMs = expiry), service.subscription(userId))

        db.googlePlaySubscriptionQueries.upsert("token-both", userId, "premium", "SUBSCRIPTION_STATE_CANCELED", expiry, 2L, 2L)
        assertEquals("stripe", service.subscription(userId).source)
    }

    @Test
    fun `the payments are the invoices that charged something, newest first`() {
        assertEquals(emptyList(), service.payments(db.insertTestUser()))

        val (userId, customerId) = userAtCheckout()
        val old = StripeInvoice("in_1", 2490, "BRL", paidAt = 100)
        val free = StripeInvoice("in_2", 0, "BRL", paidAt = 200)
        val new = StripeInvoice("in_3", 2490, "BRL", paidAt = 300)
        stripe.invoices[customerId] = listOf(old, free, new)

        assertEquals(listOf(new, old), service.payments(userId))
    }

    private fun customerIdOf(userId: String) =
        db.billingCustomerQueries.selectByUserId(userId).executeAsOne().stripe_customer_id

    @Test
    fun `deleting the account deletes the Stripe customer, which cancels the subscription`() {
        val (userId, customerId) = userAtCheckout()
        stripe.putSubscription("sub_del", customerId, "active")
        service.handle(subscriptionEvent("customer.subscription.created", "sub_del", customerId))

        service.handleAccountDeletion(userId)

        assertEquals(listOf(customerId), stripe.deletedCustomers)
        assertNull(db.billingCustomerQueries.selectByUserId(userId).executeAsOneOrNull())

        // Delivered again: nothing left to do.
        service.handleAccountDeletion(userId)
        assertEquals(listOf(customerId), stripe.deletedCustomers)
    }

    @Test
    fun `a user who never went to Stripe has nothing to cancel`() {
        val userId = db.insertTestUser()

        service.handleAccountDeletion(userId)

        assertTrue(stripe.deletedCustomers.isEmpty())
    }

    @Test
    fun `when Stripe fails the customer is kept for the retry`() {
        val (userId, customerId) = userAtCheckout()
        stripe.failDelete = true

        assertFailsWith<IllegalStateException> { service.handleAccountDeletion(userId) }
        assertEquals(customerId, customerIdOf(userId))

        stripe.failDelete = false
        service.handleAccountDeletion(userId)
        assertEquals(listOf(customerId), stripe.deletedCustomers)
    }

    @Test
    fun `an account being deleted cannot start a checkout`() {
        val userId = db.insertTestUser()
        db.userEntityQueries.setStatusPendingDeletion(userId)

        assertEquals(BillingService.CheckoutResult.UnknownUser, service.checkout(userId))
        assertTrue(stripe.customers.isEmpty())
    }

    @Test
    fun `a subscription paid during the account deletion is cancelled at once`() {
        // Checkout opened before the deletion, paid after billing's leg.
        val (userId, customerId) = userAtCheckout()
        db.userEntityQueries.setStatusPendingDeletion(userId)
        stripe.putSubscription("sub_late", customerId, "active")

        service.handle(checkoutCompleted("sub_late", customerId, userId))

        assertEquals(listOf(customerId), stripe.deletedCustomers)
        assertEquals("FREE", db.accountTypeOf(userId))
        assertNull(db.billingCustomerQueries.selectByUserId(userId).executeAsOneOrNull())
    }

    /** A free user who started Checkout: answers the user id and the Stripe customer id. */
    private fun userAtCheckout(): Pair<String, String> {
        val userId = db.insertTestUser()
        service.checkout(userId)
        return userId to db.billingCustomerQueries.selectByUserId(userId).executeAsOne().stripe_customer_id
    }

    private fun subscriptionEvent(type: String, subscriptionId: String, customerId: String) =
        StripeEvent(nextEventId(), type, subscriptionId, customerId, clientReferenceId = null)

    private fun checkoutCompleted(subscriptionId: String, customerId: String, userId: String) =
        StripeEvent(nextEventId(), "checkout.session.completed", subscriptionId, customerId, userId)

    private fun nextEventId() = "evt_${System.nanoTime()}_${eventCount++}"

    @Test
    fun `an open page is reused only for the same return, else closed and made again`() {
        val (userId, _) = userAtCheckout()
        val web = customerIdRow(userId).checkout_session_id!!

        val app = service.checkout(userId, returnTo = CheckoutReturn.APP)
        val appAgain = service.checkout(userId, returnTo = CheckoutReturn.APP)

        assertEquals(listOf(web), stripe.expiredSessions)
        val made = stripe.sessions.keys.last()
        assertEquals(CheckoutReturn.APP, stripe.sessions.getValue(made).returnTo)
        assertEquals(BillingService.CheckoutResult.Redirect("https://checkout.stripe.com/c/pay/$made"), app)
        assertEquals(app, appAgain)
        assertEquals(made, customerIdRow(userId).checkout_session_id)
    }
}
