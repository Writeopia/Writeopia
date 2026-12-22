package io.writeopia.billing

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.writeopia.app.endpoints.EndPoints
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.serialization.request.BillingCheckoutRequest
import io.writeopia.sdk.serialization.request.BillingPortalRequest
import io.writeopia.sdk.serialization.request.GooglePlayPurchaseRequest
import io.writeopia.sdk.serialization.response.BillingCurrencyLockedResponse
import io.writeopia.sdk.serialization.response.BillingPaymentsResponse
import io.writeopia.sdk.serialization.response.BillingPricesResponse
import io.writeopia.sdk.serialization.response.BillingSubscriptionResponse
import io.writeopia.sdk.serialization.response.BillingUrlResponse
import io.writeopia.sdk.serialization.response.SubscriptionResponse
import kotlinx.coroutines.CancellationException

/**
 * The billing service of the backend (`backend/micro/billing`): the subscription is paid with
 * Stripe, and its price is kept only there; in the Android app it is bought from Google Play,
 * whose purchases the backend checks ([confirmGooglePlayPurchase]).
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

    /**
     * The Stripe Checkout page where the signed-in user subscribes, paying in [currency] (ISO 4217;
     * null: the default currency of the price), to open in the browser. After it, Stripe sends the
     * browser to a page that needs no session and sends the person back to the app (the browser
     * isn't signed in: the app's session stays in the app), which sees the payment itself. The
     * backend reuses the page still open, so asking twice is harmless. The error is a
     * [CheckoutAlreadyPremium] when the account already has a subscription, and a
     * [CheckoutCurrencyLocked] when the user paid before in another currency, the only one they
     * can pay in.
     */
    suspend fun checkout(currency: String?): ResultData<String> = try {
        val response = client.post("$baseUrl/${EndPoints.billingCheckout()}") {
            contentType(ContentType.Application.Json)
            setBody(BillingCheckoutRequest(currency = currency, returnTo = BillingCheckoutRequest.RETURN_TO_APP))
        }

        when {
            response.status.isSuccess() -> ResultData.Complete(response.body<BillingUrlResponse>().url)
            response.status == HttpStatusCode.Conflict -> ResultData.Error(CheckoutAlreadyPremium())
            response.status == HttpStatusCode.UnprocessableEntity ->
                ResultData.Error(CheckoutCurrencyLocked(response.body<BillingCurrencyLockedResponse>().currency))

            else -> ResultData.Error(Exception("Checkout unavailable: ${response.status}"))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        println("billing checkout error: ${e.message}")
        ResultData.Error(e)
    }

    /**
     * Sends a Google Play purchase to the backend, which checks it with Google, acknowledges it
     * (Google refunds a purchase not acknowledged within 3 days) and answers the user's
     * subscription. Sending the same purchase again is harmless. The error is a
     * [GooglePlayPurchaseOwnedElsewhere] when the purchase was bought for another Writeopia account.
     */
    suspend fun confirmGooglePlayPurchase(
        productId: String,
        purchaseToken: String,
    ): ResultData<SubscriptionResponse> = try {
        val response = client.post("$baseUrl/${EndPoints.billingGooglePlayPurchase()}") {
            contentType(ContentType.Application.Json)
            setBody(GooglePlayPurchaseRequest(productId = productId, purchaseToken = purchaseToken))
        }

        when {
            response.status.isSuccess() -> ResultData.Complete(response.body<SubscriptionResponse>())
            response.status == HttpStatusCode.Conflict -> ResultData.Error(GooglePlayPurchaseOwnedElsewhere())
            else -> ResultData.Error(Exception("Purchase not confirmed: ${response.status}"))
        }
    } catch (e: CancellationException) {
        // The caller is gone (signed out): no result to report, the purchase is sent again later.
        throw e
    } catch (e: Exception) {
        println("google play purchase error: ${e.message}")
        ResultData.Error(e)
    }

    /**
     * Who pays the signed-in user's subscription and whether it renews, its end day written by
     * the backend for [languageTags] (most preferred first) in [timeZone] (an IANA id).
     */
    suspend fun subscription(
        languageTags: List<String>,
        timeZone: String,
    ): ResultData<BillingSubscriptionResponse> = stripeCall("subscription") {
        client.get("$baseUrl/${EndPoints.billingSubscription()}") { dateQuery(languageTags, timeZone) }
    }

    /**
     * Stops the renewal of the signed-in user's Stripe subscription: premium stays until the end
     * of the period paid for. Answers the subscription after, like [subscription]. The error is a
     * [NoStripeSubscription] when no Stripe subscription pays (Google Play's is cancelled there).
     */
    suspend fun cancelSubscription(
        languageTags: List<String>,
        timeZone: String,
    ): ResultData<BillingSubscriptionResponse> = stripeCall("cancel subscription") {
        client.post("$baseUrl/${EndPoints.billingCancelSubscription()}") { dateQuery(languageTags, timeZone) }
    }

    /**
     * What the signed-in user paid with Stripe, newest first, written by the backend for
     * [languageTags] in [timeZone] like [subscription]. Google Play payments are not here.
     */
    suspend fun payments(
        languageTags: List<String>,
        timeZone: String,
    ): ResultData<BillingPaymentsResponse> = stripeCall("payments") {
        client.get("$baseUrl/${EndPoints.billingPayments()}") { dateQuery(languageTags, timeZone) }
    }

    /**
     * The Stripe page where the signed-in user changes the card, sees the invoices and cancels,
     * to open in the browser. The error is a [NoStripeSubscription] when they never paid with Stripe.
     */
    suspend fun portal(): ResultData<String> {
        val result = stripeCall<BillingUrlResponse>("portal") {
            client.post("$baseUrl/${EndPoints.billingPortal()}") {
                contentType(ContentType.Application.Json)
                setBody(BillingPortalRequest(returnTo = BillingCheckoutRequest.RETURN_TO_APP))
            }
        }
        return when (result) {
            is ResultData.Complete -> ResultData.Complete(result.data.url)
            is ResultData.Error -> ResultData.Error(result.exception)
            else -> ResultData.Error()
        }
    }

    private suspend inline fun <reified T> stripeCall(
        name: String,
        request: () -> HttpResponse,
    ): ResultData<T> = try {
        val response = request()
        when {
            response.status.isSuccess() -> ResultData.Complete(response.body<T>())
            response.status == HttpStatusCode.NotFound -> ResultData.Error(NoStripeSubscription())
            else -> ResultData.Error(Exception("$name failed: ${response.status}"))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        println("billing $name error: ${e.message}")
        ResultData.Error(e)
    }

    private fun HttpRequestBuilder.dateQuery(languageTags: List<String>, timeZone: String) {
        if (languageTags.isNotEmpty()) parameter("languages", languageTags.joinToString(","))
        parameter("timeZone", timeZone)
    }
}

/** No Stripe subscription pays for the user: nothing to cancel from the app. */
class NoStripeSubscription : Exception("No subscription paid with Stripe")

/** The Google Play subscription on this device was bought for another Writeopia account. */
class GooglePlayPurchaseOwnedElsewhere : Exception("The purchase belongs to another account")

/** Checkout refused: the account already has a subscription (the webhook may not have come yet). */
class CheckoutAlreadyPremium : Exception("The account is already premium")

/** Checkout refused: the user paid before in [currency], the only currency they can pay in. */
class CheckoutCurrencyLocked(val currency: String) : Exception("The subscription must be paid in $currency")
