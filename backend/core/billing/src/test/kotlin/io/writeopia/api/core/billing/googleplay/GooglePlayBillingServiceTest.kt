package io.writeopia.api.core.billing.googleplay

import io.writeopia.api.core.billing.googleplay.model.PlaySubscriptionState
import io.writeopia.api.core.billing.BillingService
import io.writeopia.api.core.billing.FakeStripeGateway
import io.writeopia.api.core.billing.accountTypeOf
import io.writeopia.api.core.billing.configureTestPersistence
import io.writeopia.api.core.billing.googleplay.FakeGooglePlay.Companion.DAY
import io.writeopia.api.core.billing.insertTestUser
import io.writeopia.api.core.billing.stripe.StripeEvent
import io.writeopia.sdk.models.user.Tier
import io.writeopia.sql.WriteopiaDbBackend
import kotlinx.coroutines.runBlocking
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GooglePlayBillingServiceTest {

    private lateinit var db: WriteopiaDbBackend
    private lateinit var play: FakeGooglePlay
    private lateinit var service: GooglePlayBillingService

    @BeforeTest
    fun setUp() {
        db = configureTestPersistence()
        play = FakeGooglePlay()
        service = GooglePlayBillingService(db, client = play.client)
    }

    private fun stripeCustomer(userId: String): String =
        "cus_$userId".also { db.billingCustomerQueries.insertCustomer(userId, it, System.currentTimeMillis()) }

    private fun token() = "token-${UUID.randomUUID()}"

    private fun stateOf(token: String) = db.googlePlaySubscriptionQueries.selectByToken(token).executeAsOneOrNull()?.state

    @Test
    fun `a paid purchase is acknowledged and makes the user premium`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId)

        val result = service.confirm(userId, "premium", token)

        assertEquals(GooglePlayBillingService.ConfirmResult.Confirmed(Tier.PREMIUM), result)
        assertEquals(listOf(token), play.acknowledged)
        assertEquals("PREMIUM", db.accountTypeOf(userId))
        assertEquals(PlaySubscriptionState.ACTIVE, stateOf(token))
    }

    @Test
    fun `reporting the same purchase again changes nothing and acknowledges once`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId)

        service.confirm(userId, "premium", token)
        val again = service.confirm(userId, "premium", token)

        assertEquals(GooglePlayBillingService.ConfirmResult.Confirmed(Tier.PREMIUM), again)
        assertEquals(listOf(token), play.acknowledged)
    }

    @Test
    fun `a purchase made for another account counts for nobody else`() = runBlocking<Unit> {
        val buyer = db.insertTestUser()
        val other = db.insertTestUser()
        val token = token()
        play.put(token, accountId = buyer)

        assertEquals(GooglePlayBillingService.ConfirmResult.OwnedElsewhere, service.confirm(other, "premium", token))
        assertEquals("FREE", db.accountTypeOf(other))
        assertNull(stateOf(token))
        assertTrue(play.acknowledged.isEmpty())
    }

    @Test
    fun `a purchase without the account id counts for nobody`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = null)

        assertEquals(GooglePlayBillingService.ConfirmResult.OwnedElsewhere, service.confirm(userId, "premium", token))
    }

    @Test
    fun `an unknown token or another product is refused`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId, productId = "something_else")

        assertEquals(GooglePlayBillingService.ConfirmResult.InvalidPurchase, service.confirm(userId, "premium", "nope"))
        assertEquals(GooglePlayBillingService.ConfirmResult.InvalidPurchase, service.confirm(userId, "premium", token))
        assertEquals(GooglePlayBillingService.ConfirmResult.InvalidPurchase, service.confirm(userId, "something_else", token))
        assertEquals("FREE", db.accountTypeOf(userId))
    }

    @Test
    fun `an unknown user is refused`() = runBlocking<Unit> {
        val token = token()
        play.put(token, accountId = "nobody")

        assertEquals(GooglePlayBillingService.ConfirmResult.UnknownUser, service.confirm("nobody", "premium", token))
    }

    @Test
    fun `a pending payment is recorded but grants nothing and is not acknowledged`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId, state = PlaySubscriptionState.PENDING)

        assertEquals(GooglePlayBillingService.ConfirmResult.Confirmed(Tier.FREE), service.confirm(userId, "premium", token))
        assertTrue(play.acknowledged.isEmpty())

        // The payment goes through: Google notifies.
        play.put(token, accountId = userId)
        service.handleNotification(token)

        assertEquals("PREMIUM", db.accountTypeOf(userId))
        assertEquals(listOf(token), play.acknowledged)
    }

    @Test
    fun `when Google can't acknowledge, nothing is granted and the error goes up`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId)
        play.failAcknowledge = true

        assertFailsWith<IllegalStateException> { service.confirm(userId, "premium", token) }
        assertEquals("FREE", db.accountTypeOf(userId))
        assertNull(stateOf(token))
    }

    @Test
    fun `an acknowledgement refused because a notification acknowledged first is fine`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId)
        play.failAcknowledge = true
        play.onAcknowledge = { play.put(it, accountId = userId, acknowledged = true) }

        assertEquals(GooglePlayBillingService.ConfirmResult.Confirmed(Tier.PREMIUM), service.confirm(userId, "premium", token))
    }

    @Test
    fun `a notification links a purchase the app never reported`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId)

        service.handleNotification(token)

        assertEquals("PREMIUM", db.accountTypeOf(userId))
        assertEquals(listOf(token), play.acknowledged)
    }

    @Test
    fun `a notification for an account that is no user changes nothing`() = runBlocking<Unit> {
        val token = token()
        play.put(token, accountId = "nobody")

        service.handleNotification(token)

        assertNull(stateOf(token))
        assertTrue(play.acknowledged.isEmpty())
    }

    @Test
    fun `a cancelled subscription keeps premium until it expires`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId)
        service.confirm(userId, "premium", token)

        play.put(token, accountId = userId, state = PlaySubscriptionState.CANCELED, acknowledged = true)
        service.handleNotification(token)
        assertEquals("PREMIUM", db.accountTypeOf(userId))

        play.put(token, accountId = userId, state = PlaySubscriptionState.EXPIRED, expiryTimeMs = System.currentTimeMillis() - DAY, acknowledged = true)
        service.handleNotification(token)
        assertEquals("FREE", db.accountTypeOf(userId))
    }

    @Test
    fun `a payment on hold takes premium away until it is paid`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId)
        service.confirm(userId, "premium", token)

        play.put(token, accountId = userId, state = PlaySubscriptionState.ON_HOLD, acknowledged = true)
        service.handleNotification(token)
        assertEquals("FREE", db.accountTypeOf(userId))

        play.put(token, accountId = userId, acknowledged = true)
        service.handleNotification(token)
        assertEquals("PREMIUM", db.accountTypeOf(userId))
    }

    @Test
    fun `a token Google forgot ends the subscription`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId)
        service.confirm(userId, "premium", token)

        play.subscriptions.remove(token)
        service.handleNotification(token)

        assertEquals("FREE", db.accountTypeOf(userId))
        assertEquals(PlaySubscriptionState.EXPIRED, stateOf(token))
    }

    @Test
    fun `a resubscription replaces the purchase it links to`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val old = token()
        val new = token()
        play.put(old, accountId = userId)
        service.confirm(userId, "premium", old)

        play.put(new, accountId = userId, linkedPurchaseToken = old)
        service.confirm(userId, "premium", new)

        assertEquals(PlaySubscriptionState.REPLACED, stateOf(old))
        assertEquals("PREMIUM", db.accountTypeOf(userId))
    }

    @Test
    fun `a premium given by hand stays when the Play subscription ends`() = runBlocking<Unit> {
        val userId = db.insertTestUser(accountType = "PREMIUM")
        val token = token()
        play.put(token, accountId = userId)
        service.confirm(userId, "premium", token)

        play.put(token, accountId = userId, state = PlaySubscriptionState.EXPIRED, acknowledged = true)
        service.handleNotification(token)

        assertEquals("PREMIUM", db.accountTypeOf(userId))
    }

    @Test
    fun `the end of the Stripe subscription keeps a user who pays on Play premium, and the other way`() = runBlocking<Unit> {
        val stripe = FakeStripeGateway()
        val stripeBilling = BillingService(db, stripe)
        val userId = db.insertTestUser()
        val customerId = stripeCustomer(userId)

        stripe.putSubscription("sub_1", customerId, "active")
        stripeBilling.handle(StripeEvent(id = "evt_1-$userId", type = "customer.subscription.created", subscriptionId = "sub_1", customerId = customerId, clientReferenceId = null))
        val token = token()
        play.put(token, accountId = userId)
        service.confirm(userId, "premium", token)

        stripe.putSubscription("sub_1", customerId, "canceled")
        stripeBilling.handle(StripeEvent(id = "evt_2-$userId", type = "customer.subscription.deleted", subscriptionId = "sub_1", customerId = customerId, clientReferenceId = null))
        assertEquals("PREMIUM", db.accountTypeOf(userId))

        play.put(token, accountId = userId, state = PlaySubscriptionState.EXPIRED, acknowledged = true)
        service.handleNotification(token)
        assertEquals("FREE", db.accountTypeOf(userId))
    }

    @Test
    fun `the end of the Play subscription keeps a user who pays with Stripe premium`() = runBlocking<Unit> {
        val stripe = FakeStripeGateway()
        val stripeBilling = BillingService(db, stripe)
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId)
        service.confirm(userId, "premium", token)

        val customerId = stripeCustomer(userId)
        stripe.putSubscription("sub_1", customerId, "active")
        stripeBilling.handle(StripeEvent(id = "evt_1-$userId", type = "customer.subscription.created", subscriptionId = "sub_1", customerId = customerId, clientReferenceId = null))

        play.put(token, accountId = userId, state = PlaySubscriptionState.EXPIRED, acknowledged = true)
        service.handleNotification(token)
        assertEquals("PREMIUM", db.accountTypeOf(userId))

        stripe.putSubscription("sub_1", customerId, "canceled")
        stripeBilling.handle(StripeEvent(id = "evt_2-$userId", type = "customer.subscription.deleted", subscriptionId = "sub_1", customerId = customerId, clientReferenceId = null))
        assertEquals("FREE", db.accountTypeOf(userId))
    }

    @Test
    fun `deleting the account stops the renewals and removes the rows`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val renewing = token()
        val cancelled = token()
        val forgotten = token()
        listOf(renewing, cancelled, forgotten).forEach { play.put(it, accountId = userId) }
        listOf(renewing, cancelled, forgotten).forEach { service.confirm(userId, "premium", it) }
        play.put(cancelled, accountId = userId, state = PlaySubscriptionState.CANCELED, acknowledged = true)
        play.subscriptions.remove(forgotten)

        service.handleAccountDeletion(userId)
        service.handleAccountDeletion(userId)

        assertEquals(listOf(renewing), play.cancelled)
        assertTrue(db.googlePlaySubscriptionQueries.selectByUserId(userId).executeAsList().isEmpty())
    }

    @Test
    fun `a failed cancellation keeps the rows, for the retry`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId)
        service.confirm(userId, "premium", token)
        play.failCancel = true

        assertFailsWith<IllegalStateException> { service.handleAccountDeletion(userId) }
        assertEquals(PlaySubscriptionState.ACTIVE, stateOf(token))
    }

    @Test
    fun `a purchase made during the account deletion is cancelled, not recorded`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        db.userEntityQueries.setStatusPendingDeletion(userId)
        val token = token()
        play.put(token, accountId = userId)

        assertEquals(GooglePlayBillingService.ConfirmResult.UnknownUser, service.confirm(userId, "premium", token))
        assertEquals(listOf(token), play.cancelled)
        assertNull(stateOf(token))
    }

    @Test
    fun `a purchase Google no longer knows doesn't hold the account deletion`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId)
        service.confirm(userId, "premium", token)
        play.cancelNotFound = true

        service.handleAccountDeletion(userId)

        assertTrue(play.cancelled.isEmpty())
        assertTrue(db.googlePlaySubscriptionQueries.selectByUserId(userId).executeAsList().isEmpty())
    }

    @Test
    fun `a notification during the account deletion records nothing and stops the renewals`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        db.userEntityQueries.setStatusPendingDeletion(userId)
        val token = token()
        play.put(token, accountId = userId)

        service.handleNotification(token)

        assertEquals(listOf(token), play.cancelled)
        assertNull(stateOf(token))
    }

    @Test
    fun `a cancelled purchase with time left is acknowledged, a pending one isn't`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val cancelled = token()
        val pending = token()
        play.put(cancelled, accountId = userId, state = PlaySubscriptionState.CANCELED)
        play.put(pending, accountId = userId, state = PlaySubscriptionState.PENDING)

        service.confirm(userId, "premium", cancelled)
        service.confirm(userId, "premium", pending)

        assertEquals(listOf(cancelled), play.acknowledged)
        assertEquals("PREMIUM", db.accountTypeOf(userId))
    }

    @Test
    fun `a read that started earlier never overwrites a later one`() = runBlocking<Unit> {
        var now = 1_000L
        val service = GooglePlayBillingService(db, client = play.client, clock = { now })
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId)
        service.confirm(userId, "premium", token)

        // The app's read gets ACTIVE; before it is applied, the subscription expires and the
        // notification's read (started later) is applied first.
        now = 2_000L
        play.afterRead = {
            now = 3_000L
            play.put(token, accountId = userId, state = PlaySubscriptionState.EXPIRED, acknowledged = true)
            service.handleNotification(token)
        }
        service.confirm(userId, "premium", token)

        assertEquals(PlaySubscriptionState.EXPIRED, stateOf(token))
        assertEquals("FREE", db.accountTypeOf(userId))
    }

    @Test
    fun `a later read applied after an earlier one wins`() = runBlocking<Unit> {
        var now = 1_000L
        val service = GooglePlayBillingService(db, client = play.client, clock = { now })
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId)
        service.confirm(userId, "premium", token)

        now = 2_000L
        play.put(token, accountId = userId, state = PlaySubscriptionState.EXPIRED, acknowledged = true)
        service.handleNotification(token)

        assertEquals(PlaySubscriptionState.EXPIRED, stateOf(token))
        assertEquals("FREE", db.accountTypeOf(userId))
    }

    @Test
    fun `a late read of a replaced purchase leaves it replaced`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val old = token()
        val new = token()
        play.put(old, accountId = userId)
        service.confirm(userId, "premium", old)
        play.put(new, accountId = userId, linkedPurchaseToken = old)
        service.confirm(userId, "premium", new)

        play.put(old, accountId = userId, state = PlaySubscriptionState.CANCELED, acknowledged = true)
        service.handleNotification(old)

        assertEquals(PlaySubscriptionState.REPLACED, stateOf(old))
    }

    @Test
    fun `the reconciliation reads again the subscriptions whose period is over`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId, state = PlaySubscriptionState.CANCELED, expiryTimeMs = System.currentTimeMillis() + 1_000)
        service.confirm(userId, "premium", token)
        assertEquals("PREMIUM", db.accountTypeOf(userId))

        // The period ended and the expiry notification never came.
        val later = GooglePlayBillingService(db, client = play.client, clock = { System.currentTimeMillis() + DAY })
        play.put(token, accountId = userId, state = PlaySubscriptionState.EXPIRED, acknowledged = true)
        val (read, failed) = later.reconcileOverdue(limit = 10_000)

        assertTrue(read >= 1)
        assertEquals(0, failed)
        assertEquals("FREE", db.accountTypeOf(userId))
        assertEquals(PlaySubscriptionState.EXPIRED, stateOf(token))
    }

    @Test
    fun `the reconciliation counts what Google couldn't answer`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId, expiryTimeMs = System.currentTimeMillis() + 1_000)
        service.confirm(userId, "premium", token)
        play.failSubscription = true

        val (_, failed) = GooglePlayBillingService(db, client = play.client, clock = { System.currentTimeMillis() + DAY })
            .reconcileOverdue(limit = 10_000)

        assertTrue(failed >= 1)
        assertEquals("PREMIUM", db.accountTypeOf(userId))
    }
}
