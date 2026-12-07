package io.writeopia.billing.di

import io.writeopia.billing.BillingApi
import io.writeopia.sdk.network.injector.WriteopiaConnectionInjector

/** Billing for the app: the same connection as the other APIs. */
object BillingInjection {

    // The client is read when a request is made, so the bearer token handler set up later is used.
    private val billingApi: BillingApi by lazy {
        BillingApi(
            clientProvider = { WriteopiaConnectionInjector.singleton().httpClient() },
            baseUrl = WriteopiaConnectionInjector.getBaseUrl(),
        )
    }

    fun provideBillingApi(): BillingApi = billingApi
}
