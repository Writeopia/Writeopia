package io.writeopia.api.core.billing

import com.auth0.jwt.interfaces.JWTVerifier
import io.ktor.http.HttpStatusCode
import io.ktor.http.HttpHeaders
import io.ktor.server.request.receive
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.writeopia.api.core.auth.utils.getUserIdFromApiGateway
import io.writeopia.api.core.billing.appstore.AppStoreBillingService
import io.writeopia.api.core.billing.appstore.AppStoreContext
import io.writeopia.api.core.billing.appstore.AppStoreNotification
import io.writeopia.api.core.billing.googleplay.GooglePlayBillingService
import io.writeopia.api.core.billing.googleplay.GooglePlayContext
import io.writeopia.api.core.billing.googleplay.dto.PlayDeveloperNotification
import io.writeopia.api.core.billing.stripe.InvalidStripeEventException
import io.writeopia.api.core.billing.stripe.StripeWebhook
import io.writeopia.api.core.locale.DateFormat
import io.writeopia.api.core.locale.LanguageTag
import io.writeopia.api.core.locale.LocaleCurrency
import io.writeopia.api.core.locale.PriceFormat
import io.writeopia.app.endpoints.EndPoints
import io.writeopia.pubsub.AccountDeletionEventPayload
import io.writeopia.pubsub.decodePubsubPushData
import io.writeopia.sdk.serialization.request.AppStorePurchaseRequest
import io.writeopia.sdk.serialization.request.BillingCheckoutRequest
import io.writeopia.sdk.serialization.request.BillingPortalRequest
import io.writeopia.sdk.serialization.request.GooglePlayPurchaseRequest
import io.writeopia.sdk.serialization.response.BillingCurrencyLockedResponse
import io.writeopia.sdk.serialization.response.BillingPaymentResponse
import io.writeopia.sdk.serialization.response.BillingPaymentsResponse
import io.writeopia.sdk.serialization.response.BillingPriceResponse
import io.writeopia.sdk.serialization.response.BillingPricesResponse
import io.writeopia.sdk.serialization.response.BillingSubscriptionResponse
import io.writeopia.sdk.serialization.response.BillingUrlResponse
import io.writeopia.sdk.serialization.response.SubscriptionResponse
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import io.writeopia.sdk.models.user.Tier
import org.slf4j.LoggerFactory

private val logger = LoggerFactory.getLogger("BillingRouting")
private val json = Json { ignoreUnknownKeys = true }

/**
 * What the billing routes need; null when the service has no Stripe configuration.
 * [subscriptionCancelled] tells the account-deletion saga that the user can no longer be charged
 * (publishes `account-deletion-billing-completed`); the saga deletes the user only after it.
 * [googlePlay]: the subscriptions bought in the Android app; null where it isn't set up (tests).
 * [appStore]: the subscriptions bought in the native iOS/macOS app; null without the In-App
 * Purchase key, its routes then answering 503.
 */
class Billing(
    val service: BillingService,
    val webhook: StripeWebhook,
    val googlePlay: GooglePlayContext? = null,
    val appStore: AppStoreContext? = null,
    val subscriptionCancelled: suspend (userId: String) -> Unit,
)

/**
 * - `GET /api/billing/prices?languages=pt-BR,en`: the price in each currency, from Stripe, and
 *   the currency to show first for those languages (`LocaleCurrency`), each price written for
 *   them (`PriceFormat`). Public.
 * - `POST /api/billing/checkout`: the Checkout page where the signed-in user subscribes, in the
 *   currency of the body (`{"currency":"BRL"}`; no body: the default currency), the browser going
 *   back to the web app's paywall, or with `"returnTo":"app"` to a page sending the person back to
 *   the app that opened it (`CheckoutReturn`).
 * - `POST /api/billing/portal`: the Customer Portal of the signed-in user; with
 *   `{"returnTo":"app"}` it has no link back to the web app.
 * - `GET /api/billing/payments`: what the signed-in user paid with Stripe, newest first
 *   (`BillingPaymentsResponse`), written for the same query as the subscription below.
 * - `GET /api/billing/subscription?languages=pt-BR,en&timeZone=America/Sao_Paulo`: who pays the
 *   signed-in user's subscription (Stripe or Google Play) and whether it renews
 *   (`BillingSubscriptionResponse`, its end day written for those languages, in that zone), for
 *   the apps' settings.
 * - `POST /api/billing/subscription/cancel`: stops the renewal of the signed-in user's Stripe
 *   subscription, premium staying until the end of the period paid for; answers the subscription
 *   as above (same query). 404 when no Stripe subscription pays (Google Play's is cancelled in Google Play).
 * - `POST /api/billing/webhook`: the Stripe events. No user session: the signature is the check.
 * - `POST /api/billing/internal/events/account-deletion-requested`: the account-deletion saga,
 *   pushed by Pub/Sub. Deletes the Stripe customer, then reports the leg done; the saga waits for
 *   it before deleting the user. Not in API Gateway; only the Pub/Sub invoker identity may call it (Cloud
 *   Run IAM), like the same endpoint of the media service.
 * - `POST /api/billing/google-play/purchase`: a Google Play purchase the signed-in user made in
 *   the Android app (`{"productId","purchaseToken"}`): checked with Google, acknowledged, and the
 *   subscription answered (`SubscriptionResponse`); 409 when it was bought for another account.
 * - `POST /api/billing/internal/events/google-play`: Google Play's real-time developer
 *   notifications, pushed by Pub/Sub like the account deletion (not in API Gateway).
 * - `POST /api/billing/internal/reconciliation/google-play`: Cloud Scheduler, every hour. Reads
 *   again the Play subscriptions whose paid period ended while they still grant premium (their
 *   notification was lost or is late). Not in API Gateway; Cloud Run IAM, like the above.
 * - `POST /api/billing/app-store/purchase`: an App Store purchase the signed-in user made in the
 *   native iOS/macOS app (`{"transactionId"}`): read from the App Store Server API, and the
 *   subscription answered (`SubscriptionResponse`); 409 when it belongs to another account.
 * - `POST /api/billing/app-store/notifications`: App Store Server Notifications V2. Public, like
 *   the Stripe webhook: the notification only names a transaction, read again from Apple.
 * - `POST /api/billing/internal/reconciliation/app-store`: Cloud Scheduler, every hour, like the
 *   Google Play one.
 *
 * Without [billing] (not configured, in debug mode only) every route answers 503.
 *
 * Checkout and the portal take the user from the access token API Gateway forwards, checked with
 * [tokenVerifier] (`JwtConfig.accessVerifier`): its signature too, not only its claims, so that a
 * request that reaches the service some other way can't name another user.
 */
fun Routing.billingRoute(
    billing: Billing?,
    tokenVerifier: JWTVerifier,
    debugMode: Boolean = false,
    io: CoroutineDispatcher = Dispatchers.IO,
) {
    get("/${EndPoints.billingPrices()}") {
        val service = billing?.service ?: return@get notConfigured()

        val price = try {
            withContext(io) { service.prices() }
        } catch (e: Exception) {
            logger.error("Could not read the price from Stripe", e)
            call.respond(HttpStatusCode.ServiceUnavailable, "The prices are not available")
            return@get
        }

        // The languages are in the url, not in Accept-Language: each list is its own cache entry.
        val languages = LanguageTag.parseList(call.request.queryParameters["languages"])
        val suggested = LocaleCurrency.preferred(
            languages = languages,
            available = price.amounts.keys,
            fallback = price.defaultCurrency,
        )

        call.response.header(HttpHeaders.CacheControl, "public, max-age=300")
        call.respond(
            HttpStatusCode.OK,
            BillingPricesResponse(
                defaultCurrency = price.defaultCurrency,
                suggestedCurrency = suggested,
                prices = price.amounts.entries
                    .sortedBy { (currency, _) -> currency }
                    .map { (currency, cents) ->
                        BillingPriceResponse(currency, cents, PriceFormat.format(cents, currency, languages))
                    },
            )
        )
    }

    post("/${EndPoints.billingCheckout()}") {
        val service = billing?.service ?: return@post notConfigured()
        val userId = signedInUser(debugMode, tokenVerifier) ?: return@post

        val request = try {
            call.receiveText().takeIf { it.isNotBlank() }
                ?.let { json.decodeFromString<BillingCheckoutRequest>(it) }
        } catch (e: SerializationException) {
            call.respond(HttpStatusCode.BadRequest, "Invalid body")
            return@post
        }

        val returnTo = CheckoutReturn.fromRequest(request?.returnTo)

        when (val result = withContext(io) { service.checkout(userId, request?.currency, returnTo) }) {
            is BillingService.CheckoutResult.Redirect ->
                call.respond(HttpStatusCode.OK, BillingUrlResponse(result.url))

            BillingService.CheckoutResult.AlreadyPremium ->
                call.respond(HttpStatusCode.Conflict, "The account is already premium")

            BillingService.CheckoutResult.UnknownUser ->
                call.respond(HttpStatusCode.NotFound, "User not found")

            BillingService.CheckoutResult.UnsupportedCurrency ->
                call.respond(HttpStatusCode.BadRequest, "The subscription is not sold in that currency")

            is BillingService.CheckoutResult.CurrencyLocked ->
                call.respond(HttpStatusCode.UnprocessableEntity, BillingCurrencyLockedResponse(result.currency))
        }
    }

    post("/api/billing/internal/events/account-deletion-requested") {
        handleAccountDeletionRequested(billing, io)
    }

    post("/${EndPoints.billingGooglePlayPurchase()}") {
        val googlePlay = billing?.googlePlay ?: return@post notConfigured()
        val userId = signedInUser(debugMode, tokenVerifier) ?: return@post

        val request = try {
            json.decodeFromString<GooglePlayPurchaseRequest>(call.receiveText())
        } catch (e: IllegalArgumentException) {
            // SerializationException is one too.
            call.respond(HttpStatusCode.BadRequest, "Invalid body")
            return@post
        }

        val result = try {
            withContext(io) { GooglePlayBillingService.confirm(googlePlay, userId, request.productId, request.purchaseToken) }
        } catch (e: Exception) {
            // The app reports the purchase again later; Google refunds it only after three days.
            logger.error("Could not confirm the Google Play purchase of user {}", userId, e)
            call.respond(HttpStatusCode.ServiceUnavailable, "Google Play could not be reached")
            return@post
        }

        when (result) {
            is GooglePlayBillingService.ConfirmResult.Confirmed -> call.respond(
                HttpStatusCode.OK,
                SubscriptionResponse(premium = result.tier == Tier.PREMIUM, tier = result.tier.tierName()),
            )

            GooglePlayBillingService.ConfirmResult.OwnedElsewhere ->
                call.respond(HttpStatusCode.Conflict, "The purchase belongs to another account")

            GooglePlayBillingService.ConfirmResult.InvalidPurchase ->
                call.respond(HttpStatusCode.BadRequest, "Not a purchase of the subscription")

            GooglePlayBillingService.ConfirmResult.UnknownUser ->
                call.respond(HttpStatusCode.NotFound, "User not found")
        }
    }

    post("/${EndPoints.billingAppStorePurchase()}") {
        val appStore = billing?.appStore ?: return@post notConfigured()
        val userId = signedInUser(debugMode, tokenVerifier) ?: return@post

        val request = try {
            json.decodeFromString<AppStorePurchaseRequest>(call.receiveText())
        } catch (e: IllegalArgumentException) {
            call.respond(HttpStatusCode.BadRequest, "Invalid body")
            return@post
        }

        val result = try {
            withContext(io) { AppStoreBillingService.confirm(appStore, userId, request.transactionId) }
        } catch (e: Exception) {
            // The app reports the purchase again later (Transaction.updates, the paywall).
            logger.error("Could not confirm the App Store purchase of user {}", userId, e)
            call.respond(HttpStatusCode.ServiceUnavailable, "The App Store could not be reached")
            return@post
        }

        when (result) {
            is AppStoreBillingService.ConfirmResult.Confirmed -> call.respond(
                HttpStatusCode.OK,
                SubscriptionResponse(premium = result.tier == Tier.PREMIUM, tier = result.tier.tierName()),
            )

            AppStoreBillingService.ConfirmResult.OwnedElsewhere ->
                call.respond(HttpStatusCode.Conflict, "The purchase belongs to another account")

            AppStoreBillingService.ConfirmResult.InvalidPurchase ->
                call.respond(HttpStatusCode.BadRequest, "Not a purchase of the subscription")

            AppStoreBillingService.ConfirmResult.UnknownUser ->
                call.respond(HttpStatusCode.NotFound, "User not found")
        }
    }

    post("/${EndPoints.billingAppStoreNotifications()}") {
        handleAppStoreNotification(billing, io)
    }

    post("/api/billing/internal/reconciliation/app-store") {
        val appStore = billing?.appStore ?: return@post notConfigured()

        val (read, failed) = withContext(io) { AppStoreBillingService.reconcileOverdue(appStore) }
        call.respond(
            if (failed == 0) HttpStatusCode.OK else HttpStatusCode.InternalServerError,
            "$read read, $failed failed",
        )
    }

    post("/api/billing/internal/events/google-play") {
        handleGooglePlayNotification(billing, io)
    }

    post("/api/billing/internal/reconciliation/google-play") {
        val googlePlay = billing?.googlePlay ?: return@post notConfigured()

        val (read, failed) = withContext(io) { GooglePlayBillingService.reconcileOverdue(googlePlay) }
        // Failures are read again at the next run; 500 makes them show in Cloud Scheduler.
        call.respond(
            if (failed == 0) HttpStatusCode.OK else HttpStatusCode.InternalServerError,
            "$read read, $failed failed",
        )
    }

    post("/${EndPoints.billingPortal()}") {
        val service = billing?.service ?: return@post notConfigured()
        val userId = signedInUser(debugMode, tokenVerifier) ?: return@post

        val request = try {
            call.receiveText().takeIf { it.isNotBlank() }
                ?.let { json.decodeFromString<BillingPortalRequest>(it) }
        } catch (e: SerializationException) {
            call.respond(HttpStatusCode.BadRequest, "Invalid body")
            return@post
        }

        val url = withContext(io) { service.portal(userId, CheckoutReturn.fromRequest(request?.returnTo)) }
        if (url == null) {
            call.respond(HttpStatusCode.NotFound, "No subscription to manage")
        } else {
            call.respond(HttpStatusCode.OK, BillingUrlResponse(url))
        }
    }

    get("/${EndPoints.billingPayments()}") {
        val service = billing?.service ?: return@get notConfigured()
        val userId = signedInUser(debugMode, tokenVerifier) ?: return@get

        val payments = try {
            withContext(io) { service.payments(userId) }
        } catch (e: Exception) {
            logger.error("Could not read the payments of user {}", userId, e)
            call.respond(HttpStatusCode.ServiceUnavailable, "The payments could not be read")
            return@get
        }
        val languages = LanguageTag.parseList(call.request.queryParameters["languages"])
        val timeZone = call.request.queryParameters["timeZone"]
        call.respond(
            HttpStatusCode.OK,
            BillingPaymentsResponse(
                payments.map {
                    BillingPaymentResponse(
                        id = it.id,
                        amountCents = it.amountPaid,
                        currency = it.currency,
                        amountText = PriceFormat.format(it.amountPaid, it.currency, languages),
                        paidAt = it.paidAt * 1000,
                        paidAtText = DateFormat.format(it.paidAt * 1000, languages, timeZone),
                    )
                }
            )
        )
    }

    get("/${EndPoints.billingSubscription()}") {
        val service = billing?.service ?: return@get notConfigured()
        val userId = signedInUser(debugMode, tokenVerifier) ?: return@get

        val state = try {
            withContext(io) { service.subscription(userId) }
        } catch (e: Exception) {
            logger.error("Could not read the subscription of user {}", userId, e)
            call.respond(HttpStatusCode.ServiceUnavailable, "The subscription could not be read")
            return@get
        }
        call.respond(HttpStatusCode.OK, state.toResponse(this))
    }

    post("/${EndPoints.billingCancelSubscription()}") {
        val service = billing?.service ?: return@post notConfigured()
        val userId = signedInUser(debugMode, tokenVerifier) ?: return@post

        val state = try {
            withContext(io) { service.cancelSubscription(userId) }
        } catch (e: Exception) {
            logger.error("Could not cancel the subscription of user {}", userId, e)
            call.respond(HttpStatusCode.ServiceUnavailable, "The subscription could not be cancelled")
            return@post
        }

        if (state == null) {
            call.respond(HttpStatusCode.NotFound, "No subscription paid with Stripe")
        } else {
            call.respond(HttpStatusCode.OK, state.toResponse(this))
        }
    }

    post("/${EndPoints.billingWebhook()}") {
        if (billing == null) return@post notConfigured()

        // The signature is over the exact bytes Stripe sent.
        val payload = call.receive<ByteArray>().toString(Charsets.UTF_8)

        val event = try {
            billing.webhook.parse(payload, call.request.headers["Stripe-Signature"])
        } catch (e: InvalidStripeEventException) {
            logger.warn("Stripe webhook rejected: {}", e.message)
            call.respond(HttpStatusCode.BadRequest, e.message ?: "Invalid event")
            return@post
        }

        try {
            withContext(io) { billing.service.handle(event) }
            call.respond(HttpStatusCode.OK)
        } catch (e: Exception) {
            // Stripe retries with backoff for up to three days.
            logger.error("Stripe event {} of type {} failed", event.id, event.type, e)
            call.respond(HttpStatusCode.InternalServerError, "Could not handle the event")
        }
    }
}

/** Pub/Sub delivers again an event answered with anything but a 2xx. */
private suspend fun RoutingContext.handleAccountDeletionRequested(billing: Billing?, io: CoroutineDispatcher) {
    if (billing == null) return notConfigured()

    val payload = try {
        json.decodeFromString(AccountDeletionEventPayload.serializer(), decodePubsubPushData(call.receiveText()))
    } catch (e: IllegalArgumentException) {
        // Malformed: Pub/Sub retries it, then moves it to the dead-letter topic, where it is seen.
        logger.error("[AccountDeletion] unreadable account-deletion-requested event", e)
        call.respond(HttpStatusCode.BadRequest, "Unreadable event")
        return
    }

    try {
        withContext(io) {
            billing.service.handleAccountDeletion(payload.userId)
            billing.googlePlay?.let { GooglePlayBillingService.handleAccountDeletion(it, payload.userId) }
            // Apple can't cancel it for us: the app asked the user to cancel it in the App Store.
            billing.appStore?.let { AppStoreBillingService.handleAccountDeletion(it, payload.userId) }
        }
        // Only after Stripe and Google Play confirmed: a failure here is retried, and cancelling
        // again is harmless.
        billing.subscriptionCancelled(payload.userId)
        call.respond(HttpStatusCode.OK)
    } catch (e: Exception) {
        logger.error("[AccountDeletion] billing could not cancel for user ${payload.userId}", e)
        call.respond(HttpStatusCode.InternalServerError, "Could not cancel the subscription")
    }
}

/** Pub/Sub delivers again a notification answered with anything but a 2xx. */
private suspend fun RoutingContext.handleGooglePlayNotification(billing: Billing?, io: CoroutineDispatcher) {
    val googlePlay = billing?.googlePlay ?: return notConfigured()

    val notification = try {
        PlayDeveloperNotification.parse(decodePubsubPushData(call.receiveText()))
    } catch (e: IllegalArgumentException) {
        logger.error("Unreadable Google Play notification", e)
        call.respond(HttpStatusCode.BadRequest, "Unreadable notification")
        return
    }

    val token = notification.subscriptionPurchaseToken
    when {
        notification.testNotification != null -> logger.info("Google Play test notification received")

        // The application id of the Android app: notifications about other apps are ignored.
        notification.packageName != googlePlay.config.packageName ->
            logger.warn("Google Play notification for another app: {}", notification.packageName)

        token == null -> logger.info("Google Play notification without a subscription: ignored")

        else -> try {
            withContext(io) { GooglePlayBillingService.handleNotification(googlePlay, token) }
        } catch (e: Exception) {
            logger.error("Google Play notification failed", e)
            call.respond(HttpStatusCode.InternalServerError, "Could not handle the notification")
            return
        }
    }

    call.respond(HttpStatusCode.OK)
}

/** Apple sends again a notification answered with anything but a 2xx (5 times over 3 days). */
private suspend fun RoutingContext.handleAppStoreNotification(billing: Billing?, io: CoroutineDispatcher) {
    val appStore = billing?.appStore ?: return notConfigured()

    val notification = try {
        AppStoreNotification.parse(call.receiveText())
    } catch (e: IllegalArgumentException) {
        logger.error("Unreadable App Store notification", e)
        call.respond(HttpStatusCode.BadRequest, "Unreadable notification")
        return
    }

    val transactionId = notification.transactionId
    when {
        notification.isTest -> logger.info("App Store test notification received")

        notification.bundleId != appStore.config.bundleId ->
            logger.warn("App Store notification for another app: {}", notification.bundleId)

        transactionId == null -> logger.info("App Store notification {} without a transaction: ignored", notification.type)

        else -> try {
            logger.info("App Store notification {} {}", notification.type, notification.subtype ?: "")
            withContext(io) { AppStoreBillingService.handleNotification(appStore, transactionId, notification.environment) }
        } catch (e: Exception) {
            logger.error("App Store notification failed", e)
            call.respond(HttpStatusCode.InternalServerError, "Could not handle the notification")
            return
        }
    }

    call.respond(HttpStatusCode.OK)
}

private suspend fun RoutingContext.signedInUser(debugMode: Boolean, verifier: JWTVerifier): String? {
    val userId = if (debugMode) {
        call.getUserIdFromApiGateway(debugMode = true)
    } else {
        call.request.headers["X-Forwarded-Authorization"]
            ?.removePrefix("Bearer ")?.removePrefix("bearer ")?.trim()
            ?.let { token -> runCatching { verifier.verify(token).getClaim("userId").asString() }.getOrNull() }
    }

    if (userId.isNullOrEmpty()) {
        call.respond(HttpStatusCode.Unauthorized, "Token is not valid or has expired")
        return null
    }
    return userId
}

/** The day is written for the `languages` and in the `timeZone` of the query. */
private fun BillingService.SubscriptionState.toResponse(context: RoutingContext): BillingSubscriptionResponse {
    val query = context.call.request.queryParameters
    val languages = LanguageTag.parseList(query["languages"])
    return BillingSubscriptionResponse(
        source = source,
        renews = renews,
        periodEnd = periodEndMs,
        periodEndText = periodEndMs?.let { DateFormat.format(it, languages, query["timeZone"]) },
    )
}

private suspend fun RoutingContext.notConfigured() {
    call.respond(HttpStatusCode.ServiceUnavailable, "Billing is not configured")
}
