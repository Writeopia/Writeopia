package io.writeopia.api.core.billing.appstore

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.client.request.HttpRequestBuilder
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
import io.writeopia.api.core.billing.Billing
import io.writeopia.api.core.billing.BillingService
import io.writeopia.api.core.billing.FakeStripeGateway
import io.writeopia.api.core.billing.accountTypeOf
import io.writeopia.api.core.billing.billingRoute
import io.writeopia.api.core.billing.configureTestPersistence
import io.writeopia.api.core.billing.insertTestUser
import io.writeopia.api.core.billing.stripe.StripeWebhook
import io.writeopia.sdk.serialization.response.BillingSubscriptionResponse
import io.writeopia.sdk.serialization.response.SubscriptionResponse
import io.writeopia.sql.WriteopiaDbBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppStoreRoutingTest {

    private val tokenKey = "app-store-routing-test-key"
    private val verifier = JWT.require(Algorithm.HMAC256(tokenKey)).build()
    private lateinit var db: WriteopiaDbBackend
    private lateinit var apple: FakeAppStore
    private lateinit var billing: Billing
    private val json = Json { ignoreUnknownKeys = true }

    @BeforeTest
    fun setUp() {
        db = configureTestPersistence()
        apple = FakeAppStore()
        billing = Billing(
            service = BillingService(db, FakeStripeGateway()),
            webhook = StripeWebhook("whsec_apple"),
            appStore = AppStoreContext(db, apple.config, client = apple.client),
        ) {}
    }

    private fun originalId() = "2000${UUID.randomUUID().toString().filter { it.isDigit() }.take(12)}"

    @Test
    fun `a purchase needs a signed-in user`() = testApplication {
        module()

        assertEquals(HttpStatusCode.Unauthorized, purchase(originalId()).status)
    }

    @Test
    fun `a purchase answers the subscription`() = testApplication {
        module()
        val userId = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = userId)

        val response = purchase(original) { signedIn(userId) }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(SubscriptionResponse(premium = true, tier = "PREMIUM"), Json.decodeFromString(response.bodyAsText()))
    }

    @Test
    fun `purchases of others, unknown ones and bad bodies are refused`() = testApplication {
        module()
        val userId = db.insertTestUser()
        val other = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = other)

        assertEquals(HttpStatusCode.Conflict, purchase(original) { signedIn(userId) }.status)
        assertEquals(HttpStatusCode.BadRequest, purchase("unknown") { signedIn(userId) }.status)
        val bad = client.post("/api/billing/app-store/purchase") {
            signedIn(userId)
            contentType(ContentType.Application.Json)
            setBody("""{"other":1}""")
        }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
    }

    @Test
    fun `Apple failing answers 503`() = testApplication {
        module()
        val userId = db.insertTestUser()
        apple.fail = true

        assertEquals(HttpStatusCode.ServiceUnavailable, purchase(originalId()) { signedIn(userId) }.status)
    }

    @Test
    fun `without the App Store set up its routes answer 503`() = testApplication {
        billing = Billing(service = BillingService(db, FakeStripeGateway()), webhook = StripeWebhook("whsec_apple")) {}
        module()
        val userId = db.insertTestUser()

        assertEquals(HttpStatusCode.ServiceUnavailable, purchase(originalId()) { signedIn(userId) }.status)
        assertEquals(HttpStatusCode.ServiceUnavailable, notify(FakeAppStore.notification("TEST", null)).status)
    }

    @Test
    fun `a notification reads the subscription again`() = testApplication {
        module()
        val userId = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = userId)

        assertEquals(HttpStatusCode.OK, notify(FakeAppStore.notification("SUBSCRIBED", original)).status)
        assertEquals("PREMIUM", db.accountTypeOf(userId))

        apple.update(original) { it.copy(status = 2) }
        assertEquals(HttpStatusCode.OK, notify(FakeAppStore.notification("EXPIRED", original)).status)
        assertEquals("FREE", db.accountTypeOf(userId))
    }

    @Test
    fun `test notifications and other apps are acknowledged and ignored`() = testApplication {
        module()

        assertEquals(HttpStatusCode.OK, notify(FakeAppStore.notification("TEST", null)).status)
        assertEquals(HttpStatusCode.OK, notify(FakeAppStore.notification("DID_RENEW", "1", bundleId = "com.example.other")).status)
        assertTrue(apple.requests.isEmpty())
    }

    @Test
    fun `an unreadable notification is a bad request and a failure asks Apple to send it again`() = testApplication {
        module()
        assertEquals(HttpStatusCode.BadRequest, notify("""{"signedPayload":"not-a-jws"}""").status)
        assertEquals(HttpStatusCode.BadRequest, notify("nonsense").status)

        apple.fail = true
        assertEquals(HttpStatusCode.InternalServerError, notify(FakeAppStore.notification("DID_RENEW", originalId())).status)
    }

    @Test
    fun `the reconciliation answers what it read`() = testApplication {
        module()

        val response = client.post("/api/billing/internal/reconciliation/app-store")

        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun `the subscription source is the App Store`() = testApplication {
        module()
        val userId = db.insertTestUser()
        val original = originalId()
        apple.put(original, appAccountToken = userId)
        purchase(original) { signedIn(userId) }

        val response = client.get("/api/billing/subscription") { signedIn(userId) }

        assertEquals(HttpStatusCode.OK, response.status)
        val subscription = json.decodeFromString<BillingSubscriptionResponse>(response.bodyAsText())
        assertEquals("app_store", subscription.source)
        assertTrue(subscription.renews)
    }

    private suspend fun ApplicationTestBuilder.purchase(transactionId: String, block: HttpRequestBuilder.() -> Unit = {}) =
        client.post("/api/billing/app-store/purchase") {
            block()
            contentType(ContentType.Application.Json)
            setBody("""{"transactionId":"$transactionId"}""")
        }

    private suspend fun ApplicationTestBuilder.notify(body: String) =
        client.post("/api/billing/app-store/notifications") {
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    private fun ApplicationTestBuilder.module() {
        application {
            install(ContentNegotiation) { json() }
            routing { billingRoute(billing, verifier, debugMode = false, io = Dispatchers.Unconfined) }
        }
    }

    private fun HttpRequestBuilder.signedIn(userId: String) {
        header("X-Forwarded-Authorization", "Bearer " + JWT.create().withClaim("userId", userId).sign(Algorithm.HMAC256(tokenKey)))
    }
}
