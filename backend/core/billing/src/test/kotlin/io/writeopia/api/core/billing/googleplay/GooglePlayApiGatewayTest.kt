package io.writeopia.api.core.billing.googleplay

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** The gateway against a local server that answers like the Google Play Developer API. */
class GooglePlayApiGatewayTest {

    private lateinit var server: HttpServer
    private val requests = mutableListOf<String>()
    private val authorizations = mutableListOf<String?>()
    private var status = 200
    private var body = ""

    private lateinit var gateway: GooglePlayApiGateway

    @BeforeTest
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            requests += "${exchange.requestMethod} ${exchange.requestURI.rawPath}"
            authorizations += exchange.requestHeaders.getFirst("Authorization")
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            if (bytes.isNotEmpty()) exchange.responseBody.use { it.write(bytes) }
            exchange.close()
        }
        server.start()

        gateway = GooglePlayApiGateway(
            GooglePlayConfig(apiBaseUrl = "http://127.0.0.1:${server.address.port}"),
            accessToken = { "access-token" },
        )
    }

    @AfterTest
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun `a subscription is read from subscriptionsv2`() {
        body = """
            {"kind":"androidpublisher#subscriptionPurchaseV2","startTime":"2026-12-01T10:00:00Z",
             "regionCode":"BR","subscriptionState":"SUBSCRIPTION_STATE_ACTIVE","latestOrderId":"GPA.1",
             "linkedPurchaseToken":"old-token","acknowledgementState":"ACKNOWLEDGEMENT_STATE_PENDING",
             "externalAccountIdentifiers":{"obfuscatedExternalAccountId":"user-1"},
             "lineItems":[{"productId":"premium","expiryTime":"2027-01-01T10:00:00.123Z",
               "autoRenewingPlan":{"autoRenewEnabled":true},"offerDetails":{"basePlanId":"monthly"}}],
             "testPurchase":{}}
        """.trimIndent()

        val subscription = gateway.subscription("a/b token")

        assertEquals(
            PlaySubscription(
                state = PlaySubscriptionState.ACTIVE,
                productIds = listOf("premium"),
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
    }

    @Test
    fun `a purchase without account id or line items reads as such`() {
        body = """{"subscriptionState":"SUBSCRIPTION_STATE_EXPIRED","acknowledgementState":"ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED"}"""

        val subscription = gateway.subscription("t")

        assertNull(subscription.accountId)
        assertNull(subscription.expiryTimeMs)
        assertEquals(true, subscription.acknowledged)
    }

    @Test
    fun `an unknown token is told apart from Google failing`() {
        status = 410
        body = """{"error":{"code":410}}"""
        assertFailsWith<PlayPurchaseNotFoundException> { gateway.subscription("t") }

        status = 500
        assertFailsWith<IllegalStateException> { gateway.subscription("t") }
    }

    @Test
    fun `acknowledge and cancel post to the subscription of the product`() {
        body = ""

        gateway.acknowledge("premium", "t1")
        gateway.cancel("premium", "t2")

        assertEquals(
            listOf(
                "POST /androidpublisher/v3/applications/io.writeopia/purchases/subscriptions/premium/tokens/t1:acknowledge",
                "POST /androidpublisher/v3/applications/io.writeopia/purchases/subscriptions/premium/tokens/t2:cancel",
            ),
            requests,
        )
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
