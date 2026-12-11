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
import io.writeopia.sdk.serialization.response.BillingPriceResponse
import io.writeopia.sdk.serialization.response.BillingPricesResponse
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

        val result = api.confirmGooglePlayPurchase("premium", "token-1")

        assertEquals("https://api.example.com/api/billing/google-play/purchase", url)
        assertEquals("""{"productId":"premium","purchaseToken":"token-1"}""", sent)
        assertEquals(ResultData.Complete(SubscriptionResponse(premium = true, tier = "PREMIUM")), result)
    }

    @Test
    fun `a purchase of another account is told apart from other errors`() = runTest {
        val conflict = api(HttpStatusCode.Conflict, "{}").confirmGooglePlayPurchase("premium", "t")
        val down = api(HttpStatusCode.ServiceUnavailable, "down").confirmGooglePlayPurchase("premium", "t")

        assertIs<GooglePlayPurchaseOwnedElsewhere>((conflict as ResultData.Error).exception)
        assertTrue((down as ResultData.Error).exception !is GooglePlayPurchaseOwnedElsewhere)
    }

    @Test
    fun `a cancelled confirmation is cancelled, not an error`() = runTest {
        val engine = MockEngine { throw CancellationException("signed out") }
        val api = BillingApi(HttpClient(engine) { install(ContentNegotiation) { json() } }, "https://api.example.com")

        assertFailsWith<CancellationException> { api.confirmGooglePlayPurchase("premium", "t") }
    }
}
