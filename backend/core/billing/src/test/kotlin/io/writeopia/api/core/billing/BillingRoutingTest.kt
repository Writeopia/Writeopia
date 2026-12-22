package io.writeopia.api.core.billing

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.writeopia.api.core.billing.stripe.StripeInvoice
import io.writeopia.api.core.billing.stripe.StripeWebhook
import io.writeopia.sdk.serialization.response.BillingCurrencyLockedResponse
import io.writeopia.sdk.serialization.response.BillingPaymentResponse
import io.writeopia.sdk.serialization.response.BillingPaymentsResponse
import io.writeopia.sdk.serialization.response.BillingPriceResponse
import io.writeopia.sdk.serialization.response.BillingPricesResponse
import io.writeopia.sdk.serialization.response.BillingSubscriptionResponse
import io.writeopia.sdk.serialization.response.BillingUrlResponse
import io.writeopia.sql.WriteopiaDbBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BillingRoutingTest {

    private val secret = "whsec_routing_test"
    private val tokenKey = "routing-test-signing-key"
    private val verifier = JWT.require(Algorithm.HMAC256(tokenKey)).build()
    private lateinit var db: WriteopiaDbBackend
    private lateinit var stripe: FakeStripeGateway
    private lateinit var billing: Billing
    private val cancelledReported = mutableListOf<String>()

    @BeforeTest
    fun setUp() {
        db = configureTestPersistence()
        stripe = FakeStripeGateway()
        billing = Billing(BillingService(db, stripe), StripeWebhook(secret)) { cancelledReported += it }
    }

    @Test
    fun `checkout and portal need a signed-in user`() = testApplication {
        billingModule()

        assertEquals(HttpStatusCode.Unauthorized, client.post("/api/billing/checkout").status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/api/billing/portal").status)
    }

    @Test
    fun `a token not signed by auth is refused`() = testApplication {
        billingModule()
        val userId = db.insertTestUser()

        val forged = client.post("/api/billing/checkout") { signedIn(userId, key = "not-the-auth-key") }
        val unsigned = client.post("/api/billing/portal") {
            header("X-Forwarded-Authorization", "Bearer " + JWT.create().withClaim("userId", userId).sign(Algorithm.none()))
        }

        assertEquals(HttpStatusCode.Unauthorized, forged.status)
        assertEquals(HttpStatusCode.Unauthorized, unsigned.status)
        assertTrue(stripe.customers.isEmpty())
    }

    @Test
    fun `the subscription is read and cancelled by the signed-in user`() = testApplication {
        billingModule()
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/billing/subscription").status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/api/billing/subscription/cancel").status)

        val userId = db.insertTestUser()
        assertEquals(BillingSubscriptionResponse(), subscriptionOf(client.get("/api/billing/subscription") { signedIn(userId) }.bodyAsText()))
        assertEquals(HttpStatusCode.NotFound, client.post("/api/billing/subscription/cancel") { signedIn(userId) }.status)

        client.post("/api/billing/checkout") { signedIn(userId) }
        val customerId = db.billingCustomerQueries.selectByUserId(userId).executeAsOne().stripe_customer_id
        stripe.putSubscription("sub_r", customerId, "active")

        val cancel = client.post("/api/billing/subscription/cancel?languages=pt-BR&timeZone=America/Sao_Paulo") {
            signedIn(userId)
        }
        assertEquals(HttpStatusCode.OK, cancel.status)
        // 1_800_000_000 s is 2027-01-15T08:00Z.
        val expected = BillingSubscriptionResponse(
            "stripe",
            renews = false,
            periodEnd = 1_800_000_000_000L,
            periodEndText = "15 de janeiro de 2027",
        )
        assertEquals(expected, subscriptionOf(cancel.bodyAsText()))
        val read = client.get("/api/billing/subscription?languages=en-US") { signedIn(userId) }
        assertEquals(expected.copy(periodEndText = "January 15, 2027"), subscriptionOf(read.bodyAsText()))
    }

    @Test
    fun `the payments are read by the signed-in user, written for their languages`() = testApplication {
        billingModule()
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/billing/payments").status)

        val userId = db.insertTestUser()
        val none = client.get("/api/billing/payments") { signedIn(userId) }
        assertEquals(BillingPaymentsResponse(), Json.decodeFromString(none.bodyAsText()))

        client.post("/api/billing/checkout") { signedIn(userId) }
        val customerId = db.billingCustomerQueries.selectByUserId(userId).executeAsOne().stripe_customer_id
        stripe.invoices[customerId] = listOf(StripeInvoice("in_r", 500, "USD", paidAt = 1_800_000_000L))

        val read = client.get("/api/billing/payments?languages=en-US&timeZone=America/Sao_Paulo") { signedIn(userId) }
        assertEquals(HttpStatusCode.OK, read.status)
        assertEquals(
            BillingPaymentsResponse(
                listOf(BillingPaymentResponse("in_r", 500, "USD", "$5.00", 1_800_000_000_000L, "January 15, 2027"))
            ),
            Json.decodeFromString(read.bodyAsText()),
        )

        stripe.failList = true
        val down = client.get("/api/billing/payments") { signedIn(userId) }
        assertEquals(HttpStatusCode.ServiceUnavailable, down.status)
    }

    @Test
    fun `the portal goes back to the web app unless an app opened it`() = testApplication {
        billingModule()
        val userId = db.insertTestUser()
        client.post("/api/billing/checkout") { signedIn(userId) }

        client.post("/api/billing/portal") { signedIn(userId) }
        client.post("/api/billing/portal") {
            signedIn(userId)
            contentType(ContentType.Application.Json)
            setBody("""{"returnTo":"app"}""")
        }
        assertEquals(listOf(CheckoutReturn.WEB, CheckoutReturn.APP), stripe.portalReturns)

        val invalid = client.post("/api/billing/portal") {
            signedIn(userId)
            setBody("not json")
        }
        assertEquals(HttpStatusCode.BadRequest, invalid.status)
    }

    private fun subscriptionOf(body: String) = Json.decodeFromString<BillingSubscriptionResponse>(body)

    @Test
    fun `checkout answers the Stripe page, then the portal is available`() = testApplication {
        billingModule()
        val userId = db.insertTestUser()

        assertEquals(HttpStatusCode.NotFound, client.post("/api/billing/portal") { signedIn(userId) }.status)

        val checkout = client.post("/api/billing/checkout") { signedIn(userId) }
        assertEquals(HttpStatusCode.OK, checkout.status)
        assertTrue(Json.decodeFromString<BillingUrlResponse>(checkout.bodyAsText()).url.startsWith("https://checkout.stripe.com/"))

        val portal = client.post("/api/billing/portal") { signedIn(userId) }
        assertEquals(HttpStatusCode.OK, portal.status)
        assertTrue(Json.decodeFromString<BillingUrlResponse>(portal.bodyAsText()).url.startsWith("https://billing.stripe.com/"))
    }

    @Test
    fun `the prices are public and come from Stripe`() = testApplication {
        billingModule()

        val response = client.get("/api/billing/prices")

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(
            BillingPricesResponse(
                defaultCurrency = "USD",
                suggestedCurrency = "USD",
                prices = listOf(
                    BillingPriceResponse("BRL", 2490, "R$24.90"),
                    BillingPriceResponse("EUR", 500, "€5.00"),
                    BillingPriceResponse("USD", 500, "$5.00"),
                ),
            ),
            Json.decodeFromString<BillingPricesResponse>(response.bodyAsText()),
        )
    }

    @Test
    fun `the prices suggest the currency of the languages of the request`() = testApplication {
        billingModule()

        fun suggested(languages: String) = runBlocking {
            Json.decodeFromString<BillingPricesResponse>(
                client.get("/api/billing/prices?languages=$languages").bodyAsText()
            ).suggestedCurrency
        }

        assertEquals("BRL", suggested("pt-BR,en"))
        assertEquals("EUR", suggested("de"))
        assertEquals("USD", suggested("ja-JP"))
    }

    @Test
    fun `the prices are written for the languages of the request`() = testApplication {
        billingModule()

        val prices = Json.decodeFromString<BillingPricesResponse>(
            client.get("/api/billing/prices?languages=pt-BR,en").bodyAsText()
        ).prices

        assertEquals("R$\u00a024,90", prices.first { it.currency == "BRL" }.formatted)
        assertEquals("US$\u00a05,00", prices.first { it.currency == "USD" }.formatted)
    }

    @Test
    fun `the prices answer 503 when Stripe can't be reached`() = testApplication {
        billingModule()
        stripe.failPrice = true

        assertEquals(HttpStatusCode.ServiceUnavailable, client.get("/api/billing/prices").status)
    }

    @Test
    fun `checkout takes the currency from the body`() = testApplication {
        billingModule()
        val userId = db.insertTestUser()

        val response = client.post("/api/billing/checkout") {
            signedIn(userId)
            contentType(ContentType.Application.Json)
            setBody("""{"currency":"EUR"}""")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        val customerId = db.billingCustomerQueries.selectByUserId(userId).executeAsOne().stripe_customer_id
        assertEquals("EUR", stripe.checkoutCurrencies[customerId])
    }

    @Test
    fun `checkout answers 400 to another currency and 422 to a locked one`() = testApplication {
        billingModule()
        val userId = db.insertTestUser()

        val unsupported = client.post("/api/billing/checkout") {
            signedIn(userId)
            contentType(ContentType.Application.Json)
            setBody("""{"currency":"JPY"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, unsupported.status)

        client.post("/api/billing/checkout") { signedIn(userId) }
        val customerId = db.billingCustomerQueries.selectByUserId(userId).executeAsOne().stripe_customer_id
        stripe.customerCurrencies[customerId] = "BRL"

        val locked = client.post("/api/billing/checkout") {
            signedIn(userId)
            contentType(ContentType.Application.Json)
            setBody("""{"currency":"USD"}""")
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, locked.status)
        assertEquals(BillingCurrencyLockedResponse("BRL"), Json.decodeFromString(locked.bodyAsText()))
    }

    @Test
    fun `checkout answers 409 to a premium user`() = testApplication {
        billingModule()
        val userId = db.insertTestUser(accountType = "PREMIUM")

        assertEquals(HttpStatusCode.Conflict, client.post("/api/billing/checkout") { signedIn(userId) }.status)
    }

    @Test
    fun `a signed webhook makes the user premium`() = testApplication {
        billingModule()
        val userId = db.insertTestUser()
        stripe.putSubscription("sub_route", "cus_route", "active")
        val payload = checkoutCompletedJson("evt_route_${System.nanoTime()}", "sub_route", "cus_route", userId)

        val response = client.post("/api/billing/webhook") {
            contentType(ContentType.Application.Json)
            header("Stripe-Signature", stripeSignature(payload, secret))
            setBody(payload)
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("PREMIUM", db.accountTypeOf(userId))
    }

    @Test
    fun `a webhook with a bad signature is rejected and changes nothing`() = testApplication {
        billingModule()
        val userId = db.insertTestUser()
        stripe.putSubscription("sub_forged", "cus_forged", "active")
        val payload = checkoutCompletedJson("evt_forged_${System.nanoTime()}", "sub_forged", "cus_forged", userId)

        val response = client.post("/api/billing/webhook") {
            contentType(ContentType.Application.Json)
            header("Stripe-Signature", stripeSignature(payload, "whsec_not_ours"))
            setBody(payload)
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertEquals("FREE", db.accountTypeOf(userId))
    }

    @Test
    fun `a webhook that cannot be handled answers 500 so that Stripe retries`() = testApplication {
        billingModule()
        val userId = db.insertTestUser()
        stripe.putSubscription("sub_down", "cus_down", "active")
        stripe.failList = true
        val payload = checkoutCompletedJson("evt_down_${System.nanoTime()}", "sub_down", "cus_down", userId)

        val response = client.post("/api/billing/webhook") {
            contentType(ContentType.Application.Json)
            header("Stripe-Signature", stripeSignature(payload, secret))
            setBody(payload)
        }

        assertEquals(HttpStatusCode.InternalServerError, response.status)
    }

    @Test
    fun `the account-deletion event deletes the Stripe customer, and fails for a retry`() = testApplication {
        billingModule()
        val userId = db.insertTestUser()
        client.post("/api/billing/checkout") { signedIn(userId) }
        val customerId = db.billingCustomerQueries.selectByUserId(userId).executeAsOne().stripe_customer_id

        stripe.failDelete = true
        assertEquals(HttpStatusCode.InternalServerError, pushDeletion(userId).status)
        assertTrue(cancelledReported.isEmpty(), "the saga must keep the user while Stripe may charge")

        stripe.failDelete = false
        assertEquals(HttpStatusCode.OK, pushDeletion(userId).status)
        assertEquals(listOf(customerId), stripe.deletedCustomers)
        assertEquals(listOf(userId), cancelledReported)
    }

    @Test
    fun `a user who never paid is reported to the saga at once`() = testApplication {
        billingModule()
        val userId = db.insertTestUser()

        assertEquals(HttpStatusCode.OK, pushDeletion(userId).status)

        assertTrue(stripe.deletedCustomers.isEmpty())
        assertEquals(listOf(userId), cancelledReported)
    }

    @Test
    fun `a failed report to the saga answers 500, so that Pub-Sub retries`() = testApplication {
        val failing = Billing(BillingService(db, stripe), StripeWebhook(secret)) { error("Pub/Sub is down") }
        application {
            install(ContentNegotiation) { json() }
            routing { billingRoute(failing, verifier, debugMode = false, io = Dispatchers.Unconfined) }
        }

        assertEquals(HttpStatusCode.InternalServerError, pushDeletion(db.insertTestUser()).status)
    }

    @Test
    fun `an unreadable account-deletion event is refused`() = testApplication {
        billingModule()

        val response = client.post("/api/billing/internal/events/account-deletion-requested") {
            contentType(ContentType.Application.Json)
            setBody("""{"message":{"data":"not base64!"}}""")
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    /** What Pub/Sub pushes for account-deletion-requested. */
    private suspend fun ApplicationTestBuilder.pushDeletion(userId: String) =
        client.post("/api/billing/internal/events/account-deletion-requested") {
            contentType(ContentType.Application.Json)
            val data = java.util.Base64.getEncoder().encodeToString("""{"userId":"$userId"}""".toByteArray())
            setBody("""{"message":{"data":"$data","messageId":"1"},"subscription":"s"}""")
        }

    private fun ApplicationTestBuilder.billingModule() {
        application {
            install(ContentNegotiation) { json() }
            routing { billingRoute(billing, verifier, debugMode = false, io = Dispatchers.Unconfined) }
        }
    }

    private fun io.ktor.client.request.HttpRequestBuilder.signedIn(userId: String, key: String = tokenKey) {
        header("X-Forwarded-Authorization", "Bearer " + JWT.create().withClaim("userId", userId).sign(Algorithm.HMAC256(key)))
    }

    @Test
    fun `checkout from an app asks Stripe for the app return page`() = testApplication {
        billingModule()
        val web = db.insertTestUser()
        val app = db.insertTestUser()

        client.post("/api/billing/checkout") { signedIn(web) }
        val fromApp = client.post("/api/billing/checkout") {
            signedIn(app)
            contentType(ContentType.Application.Json)
            setBody("""{"currency":"USD","returnTo":"app"}""")
        }

        assertEquals(HttpStatusCode.OK, fromApp.status)
        assertEquals(
            listOf(CheckoutReturn.WEB, CheckoutReturn.APP),
            stripe.sessions.values.map { it.returnTo },
        )
    }
}
