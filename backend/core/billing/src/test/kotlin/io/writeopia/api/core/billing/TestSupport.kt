package io.writeopia.api.core.billing

import io.writeopia.api.core.billing.stripe.StripeGateway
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
    val subscriptions = mutableMapOf<String, StripeSubscription>()
    var retrieveCalls = 0
    var failRetrieve = false

    var price = StripePrice("price_test", "USD", mapOf("USD" to 500L, "EUR" to 500L, "BRL" to 2490L))
    var priceCalls = 0
    var failPrice = false

    /** The currency each customer was billed in, once they paid. */
    val customerCurrencies = mutableMapOf<String, String>()

    /** The currency of each Checkout page made, by customer. */
    val checkoutCurrencies = mutableMapOf<String, String>()

    override fun createCustomer(userId: String, email: String): String =
        customers.getOrPut(userId) { "cus_${UUID.randomUUID()}" }

    override fun createCheckoutSession(customerId: String, userId: String, currency: String): String {
        checkoutCurrencies[customerId] = currency
        return "https://checkout.stripe.com/c/pay/$customerId"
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

    override fun createPortalSession(customerId: String): String =
        "https://billing.stripe.com/p/session/$customerId"

    override fun retrieveSubscription(subscriptionId: String): StripeSubscription {
        retrieveCalls++
        if (failRetrieve) throw IllegalStateException("Stripe is down")
        return subscriptions.getValue(subscriptionId)
    }

    fun putSubscription(id: String, customerId: String, status: String) {
        subscriptions[id] = StripeSubscription(id, customerId, status, currentPeriodEnd = 1_800_000_000L)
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
