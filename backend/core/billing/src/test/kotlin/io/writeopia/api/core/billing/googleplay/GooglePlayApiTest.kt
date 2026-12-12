package io.writeopia.api.core.billing.googleplay

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeFully
import io.writeopia.api.core.billing.googleplay.model.GooglePlayConfig
import io.writeopia.api.core.billing.googleplay.model.PlaySubscriptionState
import io.writeopia.api.core.billing.googleplay.model.PlaySubscription
import io.writeopia.connection.UnloggedRequest
import kotlinx.coroutines.runBlocking
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/** The Play calls against a mock engine that answers like the Developer API and the metadata server. */
class GooglePlayApiTest {

    private val requests = mutableListOf<String>()
    private val authorizations = mutableListOf<String?>()
    private val unlogged = mutableListOf<Boolean>()

    private val config = GooglePlayConfig(apiBaseUrl = "https://play.example.com")
    private val deadline = 800.milliseconds

    private fun client(
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ) = HttpClient(
        MockEngine { request ->
            if (request.url.host == "metadata.google.internal") {
                return@MockEngine respond(
                    """{"access_token":"access-token","expires_in":3600}""",
                    HttpStatusCode.OK,
                    headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
            requests += "${request.method.value} ${request.url.encodedPath}"
            authorizations += request.headers[HttpHeaders.Authorization]
            unlogged += request.attributes.contains(UnloggedRequest)
            handler(request)
        }
    )

    private fun answering(status: HttpStatusCode, body: String) = client {
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
    }

    private suspend fun HttpClient.subscription(token: String) = GooglePlayApi.subscription(this, config, token, deadline)

    @Test
    fun `a subscription is read from subscriptionsv2`() = runBlocking<Unit> {
        val body = """
            {"kind":"androidpublisher#subscriptionPurchaseV2","startTime":"2026-12-01T10:00:00Z",
             "regionCode":"BR","subscriptionState":"SUBSCRIPTION_STATE_ACTIVE","latestOrderId":"GPA.1",
             "linkedPurchaseToken":"old-token","acknowledgementState":"ACKNOWLEDGEMENT_STATE_PENDING",
             "externalAccountIdentifiers":{"obfuscatedExternalAccountId":"user-1"},
             "lineItems":[{"productId":"writeopia_premium","expiryTime":"2027-01-01T10:00:00.123Z",
               "autoRenewingPlan":{"autoRenewEnabled":true},"offerDetails":{"basePlanId":"writeopia-premium-plan"}}],
             "testPurchase":{}}
        """.trimIndent()

        val subscription = answering(HttpStatusCode.OK, body).subscription("a/b token")

        assertEquals(
            PlaySubscription(
                state = PlaySubscriptionState.ACTIVE,
                productIds = listOf("writeopia_premium"),
                expiryTimeMs = Instant.parse("2027-01-01T10:00:00.123Z").toEpochMilli(),
                accountId = "user-1",
                acknowledged = false,
                linkedPurchaseToken = "old-token",
            ),
            subscription,
        )
        assertEquals(
            listOf("GET /androidpublisher/v3/applications/io.writeopia/purchases/subscriptionsv2/tokens/a%2Fb%20token"),
            requests,
        )
        assertEquals(listOf<String?>("Bearer access-token"), authorizations)
        // The url carries the purchase token: kept out of the logs of the shared client.
        assertEquals(listOf(true), unlogged)
    }

    @Test
    fun `a purchase without account id or line items reads as such`() = runBlocking<Unit> {
        val body = """{"subscriptionState":"SUBSCRIPTION_STATE_EXPIRED","acknowledgementState":"ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED"}"""

        val subscription = answering(HttpStatusCode.OK, body).subscription("t")

        assertNull(subscription.accountId)
        assertNull(subscription.expiryTimeMs)
        assertEquals(true, subscription.acknowledged)
    }

    @Test
    fun `an unknown token is told apart from Google failing`() = runBlocking<Unit> {
        assertFailsWith<PlayPurchaseNotFoundException> {
            answering(HttpStatusCode.Gone, """{"error":{"code":410}}""").subscription("t")
        }
        assertFailsWith<IllegalStateException> {
            answering(HttpStatusCode.InternalServerError, "{}").subscription("t")
        }
    }

    @Test
    fun `a 400 is an unknown token only for the reasons that say so`() = runBlocking<Unit> {
        val invalid = """{"error":{"code":400,"message":"Invalid Value","errors":[{"reason":"invalidValue","domain":"global"}]}}"""
        assertFailsWith<PlayPurchaseNotFoundException> { answering(HttpStatusCode.BadRequest, invalid).subscription("t") }

        val other = """{"error":{"code":400,"message":"Bad request","errors":[{"reason":"badRequest"}]}}"""
        assertFailsWith<IllegalStateException> { answering(HttpStatusCode.BadRequest, other).subscription("t") }
        assertFailsWith<IllegalStateException> { answering(HttpStatusCode.BadRequest, "not json").subscription("t") }
    }

    @Test
    fun `a body that stalls after the headers is cut at the deadline, as an error`() = runBlocking<Unit> {
        val body = """{"subscriptionState":"SUBSCRIPTION_STATE_ACTIVE","lineItems":[]}""".toByteArray()
        val stalling = client {
            val channel = ByteChannel(autoFlush = true)
            channel.writeFully(body, 0, body.size / 2)
            respond(
                channel,
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType to listOf("application/json"), HttpHeaders.ContentLength to listOf("${body.size}")),
            )
        }

        val started = System.currentTimeMillis()
        // An IllegalStateException, not a CancellationException: the caller isn't cancelled.
        assertFailsWith<IllegalStateException> { stalling.subscription("t") }

        assertTrue(System.currentTimeMillis() - started < 5_000, "the call waited for the stalled body")
    }

    @Test
    fun `acknowledge and cancel post to the subscription of the product`() = runBlocking<Unit> {
        val client = answering(HttpStatusCode.OK, "{}")

        GooglePlayApi.acknowledge(client, config, "writeopia_premium", "t1", deadline)
        GooglePlayApi.cancel(client, config, "writeopia_premium", "t2", deadline)

        assertEquals(
            listOf(
                "POST /androidpublisher/v3/applications/io.writeopia/purchases/subscriptions/writeopia_premium/tokens/t1:acknowledge",
                "POST /androidpublisher/v3/applications/io.writeopia/purchases/subscriptions/writeopia_premium/tokens/t2:cancel",
            ),
            requests,
        )
        assertEquals(listOf(true, true), unlogged)
    }

    @Test
    fun `the config reads the environment, with defaults`() {
        assertEquals(GooglePlayConfig(), GooglePlayConfig.fromEnv { null })
        assertEquals(
            GooglePlayConfig("io.writeopia.beta", setOf("premium", "premium_yearly"), "http://localhost:9000"),
            GooglePlayConfig.fromEnv(
                mapOf(
                    "GOOGLE_PLAY_PACKAGE_NAME" to "io.writeopia.beta",
                    "GOOGLE_PLAY_PRODUCT_IDS" to "premium, premium_yearly",
                    "GOOGLE_PLAY_API_BASE_URL" to "http://localhost:9000/",
                )::get
            ),
        )
    }
}
