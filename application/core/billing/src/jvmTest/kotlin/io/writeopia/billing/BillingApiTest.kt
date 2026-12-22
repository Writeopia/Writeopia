package io.writeopia.billing

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.serialization.response.BillingPaymentResponse
import io.writeopia.sdk.serialization.response.BillingPaymentsResponse
import io.writeopia.sdk.serialization.response.BillingPriceResponse
import io.writeopia.sdk.serialization.response.BillingPricesResponse
import io.writeopia.sdk.serialization.response.BillingSubscriptionResponse
import io.writeopia.sdk.serialization.response.SubscriptionResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class BillingApiTest {

    private fun api(status: HttpStatusCode, body: String, onRequest: (String) -> Unit = {}): BillingApi {
        val engine = MockEngine { request ->
            onRequest(request.url.toString())
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        return BillingApi(HttpClient(engine) { install(ContentNegotiation) { json() } }, "https://api.example.com")
    }

    @Test
    fun `the prices are read from the billing service`() = runTest {
        var url: String? = null
        val body = """{"defaultCurrency":"USD","suggestedCurrency":"BRL",""" +
            """"prices":[{"currency":"BRL","monthlyAmountCents":2490,"formatted":"R$ 24,90"},""" +
            """{"currency":"USD","monthlyAmountCents":500,"formatted":"US$ 5,00"}]}"""

        val result = api(HttpStatusCode.OK, body) { url = it }.prices(listOf("pt-BR", "en"))

        assertEquals("https://api.example.com/api/billing/prices?languages=pt-BR%2Cen", url)
        assertEquals(
            ResultData.Complete(
                BillingPricesResponse(
                    defaultCurrency = "USD",
                    suggestedCurrency = "BRL",
                    prices = listOf(
                        BillingPriceResponse("BRL", 2490, "R$ 24,90"),
                        BillingPriceResponse("USD", 500, "US$ 5,00"),
                    ),
                )
            ),
            result,
        )
    }

    @Test
    fun `prices that can't be read are an error`() = runTest {
        assertIs<ResultData.Error<BillingPricesResponse>>(api(HttpStatusCode.ServiceUnavailable, "down").prices(emptyList()))
        assertIs<ResultData.Error<BillingPricesResponse>>(api(HttpStatusCode.OK, "not json").prices(emptyList()))
    }

    @Test
    fun `the subscription is read with the languages and time zone, and cancelled`() = runTest {
        val urls = mutableListOf<String>()
        val body = """{"source":"stripe","renews":false,"periodEnd":1800000000000,"periodEndText":"15 de janeiro de 2027"}"""
        val api = api(HttpStatusCode.OK, body) { urls += it }

        val read = api.subscription(listOf("pt-BR", "en"), "America/Sao_Paulo")
        val cancelled = api.cancelSubscription(listOf("pt-BR"), "UTC")

        val expected = BillingSubscriptionResponse("stripe", false, 1_800_000_000_000L, "15 de janeiro de 2027")
        assertEquals(ResultData.Complete(expected), read)
        assertEquals(ResultData.Complete(expected), cancelled)
        assertEquals(
            listOf(
                "https://api.example.com/api/billing/subscription?languages=pt-BR%2Cen&timeZone=America%2FSao_Paulo",
                "https://api.example.com/api/billing/subscription/cancel?languages=pt-BR&timeZone=UTC",
            ),
            urls,
        )
    }

    @Test
    fun `the payments are read with the languages and time zone`() = runTest {
        var url: String? = null
        val body = """{"payments":[{"id":"in_1","amountCents":2490,"currency":"BRL","amountText":"R$ 24,90",""" +
            """"paidAt":1800000000000,"paidAtText":"15 de janeiro de 2027"}]}"""

        val result = api(HttpStatusCode.OK, body) { url = it }.payments(listOf("pt-BR"), "UTC")

        assertEquals("https://api.example.com/api/billing/payments?languages=pt-BR&timeZone=UTC", url)
        val payment = BillingPaymentResponse("in_1", 2490, "BRL", "R$ 24,90", 1_800_000_000_000L, "15 de janeiro de 2027")
        assertEquals(ResultData.Complete(BillingPaymentsResponse(listOf(payment))), result)
    }

    @Test
    fun `the Stripe page is asked for an app, and missing without a Stripe customer`() = runTest {
        var url: String? = null
        var body: String? = null
        val engine = MockEngine { request ->
            url = request.url.toString()
            body = request.body.toByteArray().decodeToString()
            respond(
                """{"url":"https://billing.stripe.com/p/session/1"}""",
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val api = BillingApi(HttpClient(engine) { install(ContentNegotiation) { json() } }, "https://api.example.com")

        assertEquals(ResultData.Complete("https://billing.stripe.com/p/session/1"), api.portal())
        assertEquals("https://api.example.com/api/billing/portal", url)
        assertEquals("""{"returnTo":"app"}""", body)

        val missing = api(HttpStatusCode.NotFound, "No subscription to manage").portal()
        assertIs<NoStripeSubscription>((missing as ResultData.Error).exception)
    }

    @Test
    fun `cancelling without a Stripe subscription says so`() = runTest {
        val result = api(HttpStatusCode.NotFound, "No subscription paid with Stripe").cancelSubscription(emptyList(), "UTC")
        assertIs<NoStripeSubscription>((result as ResultData.Error).exception)
    }

    @Test
    fun `a Google Play purchase is sent to the billing service, which answers the subscription`() = runTest {
        var url: String? = null
        var sent: String? = null
        val engine = MockEngine { request ->
            url = request.url.toString()
            sent = request.body.toByteArray().decodeToString()
            respond(
                """{"premium":true,"tier":"PREMIUM"}""",
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val api = BillingApi(HttpClient(engine) { install(ContentNegotiation) { json() } }, "https://api.example.com")

        val result = api.confirmGooglePlayPurchase("writeopia_premium", "token-1")

        assertEquals("https://api.example.com/api/billing/google-play/purchase", url)
        assertEquals("""{"productId":"writeopia_premium","purchaseToken":"token-1"}""", sent)
        assertEquals(ResultData.Complete(SubscriptionResponse(premium = true, tier = "PREMIUM")), result)
    }

    @Test
    fun `a purchase of another account is told apart from other errors`() = runTest {
        val conflict = api(HttpStatusCode.Conflict, "{}").confirmGooglePlayPurchase("writeopia_premium", "t")
        val down = api(HttpStatusCode.ServiceUnavailable, "down").confirmGooglePlayPurchase("writeopia_premium", "t")

        assertIs<GooglePlayPurchaseOwnedElsewhere>((conflict as ResultData.Error).exception)
        assertTrue((down as ResultData.Error).exception !is GooglePlayPurchaseOwnedElsewhere)
    }

    @Test
    fun `a cancelled confirmation is cancelled, not an error`() = runTest {
        val engine = MockEngine { throw CancellationException("signed out") }
        val api = BillingApi(HttpClient(engine) { install(ContentNegotiation) { json() } }, "https://api.example.com")

        assertFailsWith<CancellationException> { api.confirmGooglePlayPurchase("writeopia_premium", "t") }
    }

    @Test
    fun `checkout answers the Stripe page for the currency asked, going back to the app`() = runTest {
        var url: String? = null
        var body: String? = null
        val engine = MockEngine { request ->
            url = request.url.toString()
            body = request.body.toByteArray().decodeToString()
            respond(
                """{"url":"https://checkout.stripe.com/c/pay/cs_1"}""",
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val api = BillingApi(HttpClient(engine) { install(ContentNegotiation) { json() } }, "https://api.example.com")

        val result = api.checkout("BRL")

        assertEquals(ResultData.Complete("https://checkout.stripe.com/c/pay/cs_1"), result)
        assertEquals("https://api.example.com/api/billing/checkout", url)
        assertEquals("""{"currency":"BRL","returnTo":"app"}""", body)
    }

    @Test
    fun `checkout tells an account already premium and a currency locked apart`() = runTest {
        val premium = api(HttpStatusCode.Conflict, "The account is already premium").checkout("USD")
        val locked = api(HttpStatusCode.UnprocessableEntity, """{"currency":"EUR"}""").checkout("USD")
        val down = api(HttpStatusCode.ServiceUnavailable, "down").checkout(null)

        assertIs<CheckoutAlreadyPremium>((premium as ResultData.Error).exception)
        assertEquals("EUR", assertIs<CheckoutCurrencyLocked>((locked as ResultData.Error).exception).currency)
        assertIs<ResultData.Error<String>>(down)
    }
}
