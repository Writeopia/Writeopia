package io.writeopia.billing

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.http.isSuccess
import io.writeopia.app.endpoints.EndPoints
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.serialization.response.BillingPricesResponse

/**
 * The billing service of the backend (`backend/micro/billing`): the subscription is paid with
 * Stripe, and its price is kept only there.
 */
class BillingApi(
    private val clientProvider: () -> HttpClient,
    private val baseUrl: String,
) {
    constructor(client: HttpClient, baseUrl: String) : this({ client }, baseUrl)

    private val client: HttpClient get() = clientProvider()

    /**
     * The price of the monthly subscription in each currency, as Stripe has it, and the currency
     * to show first for [languageTags] (the device languages, most preferred first, such as
     * "pt-BR"): the server decides it, so every app shows the same one. Public.
     */
    suspend fun prices(languageTags: List<String>): ResultData<BillingPricesResponse> = try {
        val response = client.get("$baseUrl/${EndPoints.billingPrices()}") {
            if (languageTags.isNotEmpty()) parameter("languages", languageTags.joinToString(","))
        }

        if (response.status.isSuccess()) {
            ResultData.Complete(response.body<BillingPricesResponse>())
        } else {
            ResultData.Error(Exception("Prices unavailable: ${response.status}"))
        }
    } catch (e: Exception) {
        println("billing prices error: ${e.message}")
        ResultData.Error(e)
    }
}
