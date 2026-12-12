package io.writeopia.api.core.billing.googleplay

import io.writeopia.api.core.billing.googleplay.model.PlaySubscriptionState
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.client.request.HttpRequestBuilder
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
import io.writeopia.sdk.serialization.response.SubscriptionResponse
import io.writeopia.sql.WriteopiaDbBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import java.util.Base64
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GooglePlayRoutingTest {

    private val tokenKey = "play-routing-test-key"
    private val verifier = JWT.require(Algorithm.HMAC256(tokenKey)).build()
    private lateinit var db: WriteopiaDbBackend
    private lateinit var play: FakeGooglePlay
    private lateinit var stripe: FakeStripeGateway
    private lateinit var billing: Billing
    private val cancelledReported = mutableListOf<String>()

    @BeforeTest
    fun setUp() {
        db = configureTestPersistence()
        play = FakeGooglePlay()
        stripe = FakeStripeGateway()
        billing = Billing(
            service = BillingService(db, stripe),
            webhook = StripeWebhook("whsec_play"),
            googlePlay = GooglePlayContext(db, client = play.client),
        ) { cancelledReported += it }
    }

    private fun token() = "token-${UUID.randomUUID()}"

    @Test
    fun `a purchase needs a signed-in user`() = testApplication {
        module()

        assertEquals(HttpStatusCode.Unauthorized, purchase("writeopia_premium", token()).status)
    }

    @Test
    fun `a purchase answers the subscription`() = testApplication {
        module()
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId)

        val response = purchase("writeopia_premium", token) { signedIn(userId) }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(SubscriptionResponse(premium = true, tier = "PREMIUM"), Json.decodeFromString(response.bodyAsText()))
        assertEquals("PREMIUM", db.accountTypeOf(userId))
    }

    @Test
    fun `a purchase of another account answers 409, a bad one 400`() = testApplication {
        module()
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = "someone-else")

        assertEquals(HttpStatusCode.Conflict, purchase("writeopia_premium", token) { signedIn(userId) }.status)
        assertEquals(HttpStatusCode.BadRequest, purchase("writeopia_premium", "unknown") { signedIn(userId) }.status)
        assertEquals(HttpStatusCode.BadRequest, purchase("other", token) { signedIn(userId) }.status)

        val invalid = client.post("/api/billing/google-play/purchase") {
            signedIn(userId)
            contentType(ContentType.Application.Json)
            setBody("not json")
        }
        assertEquals(HttpStatusCode.BadRequest, invalid.status)
    }

    @Test
    fun `a purchase answers 503 when Google can't be reached`() = testApplication {
        module()
        val userId = db.insertTestUser()
        play.failSubscription = true

        assertEquals(HttpStatusCode.ServiceUnavailable, purchase("writeopia_premium", token()) { signedIn(userId) }.status)
    }

    @Test
    fun `without Google Play the routes answer 503`() = testApplication {
        val withoutPlay = Billing(BillingService(db, stripe), StripeWebhook("whsec_play")) {}
        application {
            install(ContentNegotiation) { json() }
            routing { billingRoute(withoutPlay, verifier, debugMode = false, io = Dispatchers.Unconfined) }
        }
        val userId = db.insertTestUser()

        assertEquals(HttpStatusCode.ServiceUnavailable, purchase("writeopia_premium", token()) { signedIn(userId) }.status)
        assertEquals(HttpStatusCode.ServiceUnavailable, notify("""{"packageName":"io.writeopia"}""").status)
    }

    @Test
    fun `a subscription notification reads the purchase again`() = testApplication {
        module()
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId)

        val response = notify(
            """{"version":"1.0","packageName":"io.writeopia","eventTimeMillis":"1","subscriptionNotification":""" +
                """{"version":"1.0","notificationType":4,"purchaseToken":"$token","subscriptionId":"writeopia_premium"}}"""
        )

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("PREMIUM", db.accountTypeOf(userId))
    }

    @Test
    fun `a refund notification reads the purchase again`() = testApplication {
        module()
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId)
        purchase("writeopia_premium", token) { signedIn(userId) }

        play.put(token, accountId = userId, state = PlaySubscriptionState.EXPIRED, acknowledged = true)
        val response = notify(
            """{"packageName":"io.writeopia","voidedPurchaseNotification":""" +
                """{"purchaseToken":"$token","orderId":"GPA.1","productType":1,"refundType":1}}"""
        )

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("FREE", db.accountTypeOf(userId))
    }

    @Test
    fun `test notifications and other apps are answered and ignored`() = testApplication {
        module()
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId)

        assertEquals(HttpStatusCode.OK, notify("""{"packageName":"io.writeopia","testNotification":{"version":"1.0"}}""").status)
        val other = notify("""{"packageName":"com.other","subscriptionNotification":{"purchaseToken":"$token"}}""")

        assertEquals(HttpStatusCode.OK, other.status)
        assertEquals("FREE", db.accountTypeOf(userId))
    }

    @Test
    fun `a notification that fails answers 500, so that Pub-Sub retries`() = testApplication {
        module()
        play.failSubscription = true

        val response = notify("""{"packageName":"io.writeopia","subscriptionNotification":{"purchaseToken":"t"}}""")

        assertEquals(HttpStatusCode.InternalServerError, response.status)
    }

    @Test
    fun `an unreadable notification is refused`() = testApplication {
        module()

        val response = client.post("/api/billing/internal/events/google-play") {
            contentType(ContentType.Application.Json)
            setBody("""{"message":{"data":"not base64!"}}""")
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun `the account deletion stops the Play renewals before it is reported`() = testApplication {
        module()
        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId)
        purchase("writeopia_premium", token) { signedIn(userId) }

        val data = Base64.getEncoder().encodeToString("""{"userId":"$userId"}""".toByteArray())
        val response = client.post("/api/billing/internal/events/account-deletion-requested") {
            contentType(ContentType.Application.Json)
            setBody("""{"message":{"data":"$data","messageId":"1"},"subscription":"s"}""")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(listOf(token), play.cancelled)
        assertEquals(listOf(userId), cancelledReported)
        assertTrue(db.googlePlaySubscriptionQueries.selectByUserId(userId).executeAsList().isEmpty())
    }

    @Test
    fun `the reconciliation answers 200, or 500 when a read failed`() = testApplication {
        module()

        assertEquals(HttpStatusCode.OK, client.post("/api/billing/internal/reconciliation/google-play").status)

        val userId = db.insertTestUser()
        val token = token()
        play.put(token, accountId = userId, expiryTimeMs = System.currentTimeMillis() + 300)
        purchase("writeopia_premium", token) { signedIn(userId) }
        Thread.sleep(400)
        play.failSubscription = true

        assertEquals(HttpStatusCode.InternalServerError, client.post("/api/billing/internal/reconciliation/google-play").status)
    }

    private suspend fun ApplicationTestBuilder.purchase(
        productId: String,
        token: String,
        block: HttpRequestBuilder.() -> Unit = {},
    ) = client.post("/api/billing/google-play/purchase") {
        block()
        contentType(ContentType.Application.Json)
        setBody("""{"productId":"$productId","purchaseToken":"$token"}""")
    }

    /** What Pub/Sub pushes for a notification of Google Play. */
    private suspend fun ApplicationTestBuilder.notify(notification: String) =
        client.post("/api/billing/internal/events/google-play") {
            contentType(ContentType.Application.Json)
            val data = Base64.getEncoder().encodeToString(notification.toByteArray())
            setBody("""{"message":{"data":"$data","messageId":"1"},"subscription":"s"}""")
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
