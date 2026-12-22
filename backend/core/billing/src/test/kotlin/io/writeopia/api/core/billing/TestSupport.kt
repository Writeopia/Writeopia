package io.writeopia.api.core.billing

import io.writeopia.api.core.billing.stripe.StripeCheckoutSession
import io.writeopia.api.core.billing.stripe.StripeGateway
import io.writeopia.api.core.billing.stripe.StripeInvoice
import io.writeopia.api.core.billing.stripe.StripePrice
import io.writeopia.api.core.billing.stripe.StripeSubscription
import io.writeopia.databse.HikariCp
import io.writeopia.databse.createWriteopiaSchema
import io.writeopia.sql.WriteopiaDbBackend
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

fun configureTestPersistence(): WriteopiaDbBackend {
    val driver = HikariCp.driver(debugMode = true)
    HikariCp.initializeSchemaIfNeeded(::createWriteopiaSchema)
    return WriteopiaDbBackend(driver)
}

/** Inserts an active user and answers its id. */
fun WriteopiaDbBackend.insertTestUser(accountType: String = "FREE"): String {
    val userId = "billing-test-${UUID.randomUUID()}"
    userEntityQueries.insertUser(
        id = userId,
        name = "Test User",
        username = "billing${userId.takeLast(12)}",
        created_at = System.currentTimeMillis(),
        email = "$userId@example.com",
        password = "hashedpassword",
        salt = "salt",
        confirmation_code = null,
        confirmation_code_expiry = null,
        account_type = accountType,
        status = "ACTIVE"
    )
    return userId
}

fun WriteopiaDbBackend.accountTypeOf(userId: String): String? =
    userEntityQueries.selectAccountTypeById(userId).executeAsOneOrNull()

/** Stripe in memory: customers and subscriptions are what the test puts there. */
class FakeStripeGateway : StripeGateway {
    val customers = mutableMapOf<String, String>()
    val subscriptions = java.util.concurrent.ConcurrentHashMap<String, StripeSubscription>()
    var retrieveCalls = 0
    var listCalls = 0
    var failList = false
    private var created = 0L

    /** Runs when a customer is created: lets a test act in the middle of a checkout. */
    var onCreateCustomer: (String) -> Unit = {}

    /** The Checkout pages made, by id. */
    val sessions = mutableMapOf<String, StripeCheckoutSession>()
    val expiredSessions = mutableListOf<String>()

    var price = StripePrice("price_test", "USD", mapOf("USD" to 500L, "EUR" to 500L, "BRL" to 2490L))
    var priceCalls = 0
    var failPrice = false

    /** The currency each customer was billed in, once they paid. */
    val customerCurrencies = mutableMapOf<String, String>()

    /** The currency of each Checkout page made, by customer. */
    val checkoutCurrencies = mutableMapOf<String, String>()

    override fun createCustomer(userId: String, email: String): String =
        customers.getOrPut(userId) { "cus_${UUID.randomUUID()}" }.also { onCreateCustomer(userId) }

    override fun createCheckoutSession(
        customerId: String,
        userId: String,
        currency: String,
        returnTo: CheckoutReturn,
    ): StripeCheckoutSession {
        checkoutCurrencies[customerId] = currency
        val id = "cs_${sessions.size + 1}_$customerId"
        return StripeCheckoutSession(id, "https://checkout.stripe.com/c/pay/$id", "open", currency, returnTo = returnTo)
            .also { sessions[id] = it }
    }

    override fun retrieveCheckoutSession(sessionId: String): StripeCheckoutSession = sessions.getValue(sessionId)

    override fun expireCheckoutSession(sessionId: String) {
        expiredSessions += sessionId
        sessions[sessionId] = sessions.getValue(sessionId).copy(status = "expired", url = null)
    }

    /** Runs after a list was read, before it is answered: lets a test hold a handler there. */
    @Volatile
    var afterList: () -> Unit = {}

    override fun listSubscriptions(customerId: String): List<StripeSubscription> {
        listCalls++
        if (failList) throw IllegalStateException("Stripe is down")
        val read = synchronized(subscriptions) { subscriptions.values.filter { it.customerId == customerId } }
        afterList()
        return read
    }

    override fun retrievePrice(): StripePrice {
        priceCalls++
        if (failPrice) throw IllegalStateException("Stripe is down")
        return price
    }

    override fun customerCurrency(customerId: String): String? = customerCurrencies[customerId]

    val deletedCustomers = mutableListOf<String>()
    var failDelete = false

    override fun deleteCustomer(customerId: String) {
        if (failDelete) throw IllegalStateException("Stripe is down")
        deletedCustomers += customerId
    }

    /** Where each Customer Portal page goes back to, in order. */
    val portalReturns = mutableListOf<CheckoutReturn>()

    override fun createPortalSession(customerId: String, returnTo: CheckoutReturn): String {
        portalReturns += returnTo
        return "https://billing.stripe.com/p/session/$customerId"
    }

    /** The paid invoices of each customer. */
    val invoices = mutableMapOf<String, List<StripeInvoice>>()

    override fun listPaidInvoices(customerId: String): List<StripeInvoice> {
        if (failList) throw IllegalStateException("Stripe is down")
        return invoices[customerId].orEmpty()
    }

    override fun retrieveSubscription(subscriptionId: String): StripeSubscription {
        retrieveCalls++
        return subscriptions.getValue(subscriptionId)
    }

    val cancelledAtPeriodEnd = mutableListOf<String>()

    override fun cancelAtPeriodEnd(subscriptionId: String): StripeSubscription {
        cancelledAtPeriodEnd += subscriptionId
        val subscription = subscriptions.getValue(subscriptionId)
        return subscription.copy(cancelAt = subscription.currentPeriodEnd).also { subscriptions[subscriptionId] = it }
    }

    /** Adds or changes a subscription; one added later counts as created later. */
    fun putSubscription(id: String, customerId: String, status: String) {
        val createdAt = subscriptions[id]?.created ?: ++created
        subscriptions[id] = StripeSubscription(id, customerId, status, currentPeriodEnd = 1_800_000_000L, created = createdAt)
    }
}

/** The Stripe-Signature header Stripe would send for [payload]. */
fun stripeSignature(
    payload: String,
    secret: String,
    timestamp: Long = System.currentTimeMillis() / 1000,
): String {
    val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(secret.toByteArray(), "HmacSHA256")) }
    val signature = mac.doFinal("$timestamp.$payload".toByteArray()).joinToString("") { "%02x".format(it) }
    return "t=$timestamp,v1=$signature"
}

fun subscriptionEventJson(eventId: String, type: String, subscriptionId: String, customerId: String): String =
    """
    {"id":"$eventId","object":"event","type":"$type",
     "data":{"object":{"id":"$subscriptionId","object":"subscription","customer":"$customerId","status":"active"}}}
    """.trimIndent()

fun checkoutCompletedJson(eventId: String, subscriptionId: String?, customerId: String, userId: String): String {
    val subscription = subscriptionId?.let { "\"$it\"" } ?: "null"
    return """
    {"id":"$eventId","object":"event","type":"checkout.session.completed",
     "data":{"object":{"id":"cs_test_1","object":"checkout.session","customer":"$customerId",
       "subscription":$subscription,"client_reference_id":"$userId","mode":"subscription"}}}
    """.trimIndent()
}
