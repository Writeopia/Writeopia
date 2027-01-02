package io.writeopia.api.core.billing.appstore

import io.writeopia.api.core.billing.BillingService
import io.writeopia.api.core.billing.FakeStripeGateway
import io.writeopia.api.core.billing.accountTypeOf
import io.writeopia.api.core.billing.appstore.FakeAppStore.Companion.DAY
import io.writeopia.api.core.billing.appstore.model.AppStoreEnvironment
import io.writeopia.api.core.billing.appstore.model.AppStoreStatus
import io.writeopia.api.core.billing.configureTestPersistence
import io.writeopia.api.core.billing.googleplay.FakeGooglePlay
import io.writeopia.api.core.billing.googleplay.GooglePlayBillingService
import io.writeopia.api.core.billing.googleplay.GooglePlayContext
import io.writeopia.api.core.billing.insertTestUser
import io.writeopia.sdk.models.user.Tier
import io.writeopia.sql.WriteopiaDbBackend
import kotlinx.coroutines.runBlocking
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppStoreBillingServiceTest {

    private lateinit var db: WriteopiaDbBackend
    private lateinit var apple: FakeAppStore
    private lateinit var context: AppStoreContext

    @BeforeTest
    fun setUp() {
        db = configureTestPersistence()
        apple = FakeAppStore()
        context = AppStoreContext(db, apple.config, client = apple.client)
    }

    private fun originalId() = "2000${UUID.randomUUID().toString().filter { it.isDigit() }.take(12)}"

    private fun rowOf(originalId: String) =
        db.appStoreSubscriptionQueries.selectByOriginalTransactionId(originalId).executeAsOneOrNull()

    @Test
    fun `an active purchase makes the user premium`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = userId)

        val result = AppStoreBillingService.confirm(context, userId, original)

        assertEquals(AppStoreBillingService.ConfirmResult.Confirmed(Tier.PREMIUM), result)
        assertEquals("PREMIUM", db.accountTypeOf(userId))
        assertEquals(AppStoreStatus.ACTIVE, rowOf(original)?.status)
        assertEquals("Production", rowOf(original)?.environment)
    }

    @Test
    fun `any transaction of the subscription finds it`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = userId, transactionIds = setOf("renewal-2"))

        assertEquals(
            AppStoreBillingService.ConfirmResult.Confirmed(Tier.PREMIUM),
            AppStoreBillingService.confirm(context, userId, "renewal-2"),
        )
        assertEquals(AppStoreStatus.ACTIVE, rowOf(original)?.status)
    }

    @Test
    fun `the account token is compared without case`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = userId.uppercase())

        assertEquals(
            AppStoreBillingService.ConfirmResult.Confirmed(Tier.PREMIUM),
            AppStoreBillingService.confirm(context, userId, original),
        )
        assertEquals(userId, rowOf(original)?.user_id)
    }

    @Test
    fun `reporting the same purchase again changes nothing`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = userId)

        AppStoreBillingService.confirm(context, userId, original)
        val again = AppStoreBillingService.confirm(context, userId, original)

        assertEquals(AppStoreBillingService.ConfirmResult.Confirmed(Tier.PREMIUM), again)
        assertEquals(1, db.appStoreSubscriptionQueries.selectByUserId(userId).executeAsList().size)
    }

    @Test
    fun `a purchase made for another account counts for nobody else`() = runBlocking<Unit> {
        val buyer = db.insertTestUser()
        val other = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = buyer)

        assertEquals(AppStoreBillingService.ConfirmResult.OwnedElsewhere, AppStoreBillingService.confirm(context, other, original))
        assertEquals("FREE", db.accountTypeOf(other))
        assertNull(rowOf(original))
    }

    @Test
    fun `a purchase without an account token is claimed by the first user who reports it`() = runBlocking<Unit> {
        val first = db.insertTestUser()
        val second = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = null)

        assertEquals(AppStoreBillingService.ConfirmResult.Confirmed(Tier.PREMIUM), AppStoreBillingService.confirm(context, first, original))
        assertEquals(AppStoreBillingService.ConfirmResult.OwnedElsewhere, AppStoreBillingService.confirm(context, second, original))
        assertEquals("FREE", db.accountTypeOf(second))
    }

    @Test
    fun `another product or app is not a purchase of the subscription`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val otherProduct = originalId()
        val otherApp = originalId()
        apple.put(otherProduct, appAccountToken = userId, productId = "something_else")
        apple.put(otherApp, appAccountToken = userId, bundleId = "com.example.other")

        assertEquals(AppStoreBillingService.ConfirmResult.InvalidPurchase, AppStoreBillingService.confirm(context, userId, otherProduct))
        assertEquals(AppStoreBillingService.ConfirmResult.InvalidPurchase, AppStoreBillingService.confirm(context, userId, otherApp))
        assertEquals(AppStoreBillingService.ConfirmResult.InvalidPurchase, AppStoreBillingService.confirm(context, userId, "unknown"))
        assertEquals("FREE", db.accountTypeOf(userId))
    }

    @Test
    fun `a sandbox purchase is found after production and keeps its environment`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = userId, environment = AppStoreEnvironment.SANDBOX)

        assertEquals(AppStoreBillingService.ConfirmResult.Confirmed(Tier.PREMIUM), AppStoreBillingService.confirm(context, userId, original))
        assertEquals(listOf("production.test", "sandbox.test"), apple.requests.map { it.url.host })
        assertEquals("Sandbox", rowOf(original)?.environment)
    }

    @Test
    fun `without the sandbox a sandbox purchase is unknown`() = runBlocking<Unit> {
        context = context.copy(config = apple.config.copy(allowSandbox = false))
        val userId = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = userId, environment = AppStoreEnvironment.SANDBOX)

        assertEquals(AppStoreBillingService.ConfirmResult.InvalidPurchase, AppStoreBillingService.confirm(context, userId, original))
        assertEquals(listOf("production.test"), apple.requests.map { it.url.host })
    }

    @Test
    fun `an unknown user or one being deleted gets nothing`() = runBlocking<Unit> {
        val deleting = db.insertTestUser()
        db.userEntityQueries.setStatusPendingDeletion(deleting)
        val original = originalId()
        apple.put(original, appAccountToken = deleting)

        assertEquals(AppStoreBillingService.ConfirmResult.UnknownUser, AppStoreBillingService.confirm(context, "nobody", original))
        assertEquals(AppStoreBillingService.ConfirmResult.UnknownUser, AppStoreBillingService.confirm(context, deleting, original))
        assertNull(rowOf(original))
    }

    @Test
    fun `Apple failing is an error, so the app reports it again`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        apple.fail = true

        assertFailsWith<IllegalStateException> { AppStoreBillingService.confirm(context, userId, originalId()) }
    }

    @Test
    fun `an expiry notification makes the user free again`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = userId)
        AppStoreBillingService.confirm(context, userId, original)

        apple.update(original) { it.copy(status = 2, autoRenew = false) }
        AppStoreBillingService.handleNotification(context, original, AppStoreEnvironment.PRODUCTION)

        assertEquals("FREE", db.accountTypeOf(userId))
        assertEquals(AppStoreStatus.EXPIRED, rowOf(original)?.status)
    }

    @Test
    fun `a refund takes premium back`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = userId)
        AppStoreBillingService.confirm(context, userId, original)

        apple.update(original) { it.copy(status = 5) }
        AppStoreBillingService.handleNotification(context, original, null)

        assertEquals("FREE", db.accountTypeOf(userId))
    }

    @Test
    fun `the grace period keeps premium and the billing retry doesn't`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = userId, status = 4)

        AppStoreBillingService.confirm(context, userId, original)
        assertEquals("PREMIUM", db.accountTypeOf(userId))

        apple.update(original) { it.copy(status = 3) }
        AppStoreBillingService.handleNotification(context, original, null)
        assertEquals("FREE", db.accountTypeOf(userId))
    }

    @Test
    fun `a notification links a purchase the app never reported`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = userId)

        AppStoreBillingService.handleNotification(context, original, AppStoreEnvironment.PRODUCTION)

        assertEquals("PREMIUM", db.accountTypeOf(userId))
        assertEquals(userId, rowOf(original)?.user_id)
    }

    @Test
    fun `a notification without a known user records nothing`() = runBlocking<Unit> {
        val original = originalId()
        apple.put(original, appAccountToken = null)

        AppStoreBillingService.handleNotification(context, original, AppStoreEnvironment.PRODUCTION)

        assertNull(rowOf(original))
    }

    @Test
    fun `a notification only asks the environment it names`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = userId, environment = AppStoreEnvironment.SANDBOX)

        AppStoreBillingService.handleNotification(context, original, AppStoreEnvironment.SANDBOX)

        assertEquals(listOf("sandbox.test"), apple.requests.map { it.url.host })
        assertEquals("PREMIUM", db.accountTypeOf(userId))
    }

    @Test
    fun `an older read never overwrites a newer one`() = runBlocking<Unit> {
        var now = 1_000_000L
        context = context.copy(clock = { now })
        val userId = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = userId)
        AppStoreBillingService.confirm(context, userId, original)

        // A read that started earlier than the stored one, finishing later.
        db.appStoreSubscriptionQueries.upsert(original, userId, "writeopia_premium_monthly", AppStoreStatus.ACTIVE, null, true, "Production", now, now + 10)
        apple.update(original) { it.copy(status = 2) }
        now += 5
        AppStoreBillingService.handleNotification(context, original, null)

        assertEquals(AppStoreStatus.ACTIVE, rowOf(original)?.status)
    }

    @Test
    fun `the reconciliation reads again what expired without a notification`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = userId, expiresAtMs = System.currentTimeMillis() - DAY)
        AppStoreBillingService.confirm(context, userId, original)
        assertEquals("PREMIUM", db.accountTypeOf(userId))

        apple.update(original) { it.copy(status = 2) }
        val (read, failed) = AppStoreBillingService.reconcileOverdue(context)

        assertTrue(read >= 1)
        assertEquals(0, failed)
        assertEquals("FREE", db.accountTypeOf(userId))
    }

    @Test
    fun `a user made premium by hand stays premium`() = runBlocking<Unit> {
        val userId = db.insertTestUser(accountType = "PREMIUM")
        val original = originalId()
        apple.put(original, appAccountToken = userId, status = 2)

        AppStoreBillingService.confirm(context, userId, original)

        assertEquals("PREMIUM", db.accountTypeOf(userId))
    }

    @Test
    fun `the end of the App Store subscription keeps premium while Google Play pays`() = runBlocking<Unit> {
        val play = FakeGooglePlay()
        val playContext = GooglePlayContext(db, client = play.client)
        val userId = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = userId)
        play.put("play-$original", accountId = userId)

        AppStoreBillingService.confirm(context, userId, original)
        GooglePlayBillingService.confirm(playContext, userId, "writeopia_premium", "play-$original")
        apple.update(original) { it.copy(status = 2) }
        AppStoreBillingService.handleNotification(context, original, null)

        assertEquals("PREMIUM", db.accountTypeOf(userId))
    }

    @Test
    fun `the account deletion removes the rows`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = userId)
        AppStoreBillingService.confirm(context, userId, original)

        AppStoreBillingService.handleAccountDeletion(context, userId)
        AppStoreBillingService.handleAccountDeletion(context, userId)

        assertNull(rowOf(original))
    }

    @Test
    fun `the subscription says the App Store pays and whether it renews`() = runBlocking<Unit> {
        val service = BillingService(db, FakeStripeGateway())
        val userId = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = userId, autoRenew = false)
        AppStoreBillingService.confirm(context, userId, original)

        val state = service.subscription(userId)

        assertEquals(BillingService.SubscriptionState.APP_STORE, state.source)
        assertFalse(state.renews)
        assertEquals(apple.subscriptions.getValue(original).expiresAtMs, state.periodEndMs)
    }

    @Test
    fun `a retryable 404 from Apple is an error, not an unknown purchase`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        apple.notFoundCode = 4040006 // OriginalTransactionIdNotFoundRetryableError

        assertFailsWith<IllegalStateException> { AppStoreBillingService.confirm(context, userId, originalId()) }
        assertFailsWith<IllegalStateException> {
            AppStoreBillingService.handleNotification(context, originalId(), AppStoreEnvironment.PRODUCTION)
        }
    }

    @Test
    fun `every subscription Apple answers is recorded, not only the first`() = runBlocking<Unit> {
        val userId = db.insertTestUser()
        val expired = originalId()
        val active = originalId()
        apple.put(expired, appAccountToken = userId, status = 2, customer = userId)
        apple.put(active, appAccountToken = userId, customer = userId)

        val result = AppStoreBillingService.confirm(context, userId, active)

        assertEquals(AppStoreBillingService.ConfirmResult.Confirmed(Tier.PREMIUM), result)
        assertEquals(AppStoreStatus.EXPIRED, rowOf(expired)?.status)
        assertEquals(AppStoreStatus.ACTIVE, rowOf(active)?.status)

        apple.update(active) { it.copy(status = 5) }
        AppStoreBillingService.handleNotification(context, active, AppStoreEnvironment.PRODUCTION)
        assertEquals(AppStoreStatus.REVOKED, rowOf(active)?.status)
        assertEquals("FREE", db.accountTypeOf(userId))
    }

    @Test
    fun `of two first claims at once the second one is told it belongs elsewhere`() = runBlocking<Unit> {
        val first = db.insertTestUser()
        val second = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = null)

        // The first claim's row, written and not committed yet.
        val written = CountDownLatch(1)
        val commit = CountDownLatch(1)
        val firstClaim = thread {
            db.transaction {
                db.appStoreSubscriptionQueries.upsert(original, first, "p", AppStoreStatus.ACTIVE, null, true, "Production", 1, 1)
                written.countDown()
                commit.await(10, TimeUnit.SECONDS)
            }
        }
        written.await(10, TimeUnit.SECONDS)

        // The second claim takes its snapshot, finds no row and waits on the first one's insert.
        var result: AppStoreBillingService.ConfirmResult? = null
        val secondClaim = thread { result = runBlocking { AppStoreBillingService.confirm(context, second, original) } }
        Thread.sleep(1500)
        commit.countDown()
        firstClaim.join()
        secondClaim.join()

        assertEquals(AppStoreBillingService.ConfirmResult.OwnedElsewhere, result)
        assertEquals(first, rowOf(original)?.user_id)
    }

    @Test
    fun `the reconciliation takes the subscriptions it tried longest ago first`() = runBlocking<Unit> {
        var now = 10_000L
        val clocked = AppStoreContext(db, apple.config, client = apple.client, clock = { now })
        val userId = db.insertTestUser()
        val older = originalId()
        val newer = originalId()
        // Apple still says ACTIVE for both, so they stay overdue after each read.
        apple.put(older, appAccountToken = userId, expiresAtMs = 1_000, customer = older)
        apple.put(newer, appAccountToken = userId, expiresAtMs = 2_000, customer = newer)
        AppStoreBillingService.confirm(clocked, userId, older)
        AppStoreBillingService.confirm(clocked, userId, newer)

        suspend fun readByReconciliation(): String {
            apple.requests.clear()
            now++
            AppStoreBillingService.reconcileOverdue(clocked, limit = 1).let { (read, _) -> assertEquals(1, read) }
            return apple.requests.single().url.segments.last()
        }

        assertEquals(older, readByReconciliation())
        assertEquals(newer, readByReconciliation())
        assertEquals(older, readByReconciliation())
    }

    @Test
    fun `the subscription shown is a renewing one before one that ends later`() = runBlocking<Unit> {
        val service = BillingService(db, FakeStripeGateway())
        val userId = db.insertTestUser()
        val renewing = originalId()
        val cancelled = originalId()
        apple.put(renewing, appAccountToken = userId, expiresAtMs = System.currentTimeMillis() + DAY)
        apple.put(cancelled, appAccountToken = userId, expiresAtMs = System.currentTimeMillis() + 30 * DAY, autoRenew = false)
        AppStoreBillingService.confirm(context, userId, renewing)
        AppStoreBillingService.confirm(context, userId, cancelled)

        val state = service.subscription(userId)

        assertEquals(BillingService.SubscriptionState.APP_STORE, state.source)
        assertTrue(state.renews)
        assertEquals(apple.subscriptions.getValue(renewing).expiresAtMs, state.periodEndMs)
    }
}
