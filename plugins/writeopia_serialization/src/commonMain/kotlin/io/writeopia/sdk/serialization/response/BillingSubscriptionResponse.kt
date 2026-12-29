package io.writeopia.sdk.serialization.response

import kotlinx.serialization.Serializable

/**
 * Who pays the signed-in user's subscription, for the account settings of the apps
 * (`GET /api/billing/subscription`, and the answer of `POST /api/billing/subscription/cancel`).
 *
 * @property source "stripe" (cancelled from the apps), "google_play" (cancelled in Google Play),
 * "app_store" (cancelled in the App Store), or null when no subscription pays: free, or premium given by hand.
 * @property renews Whether it renews at [periodEnd]; false once the renewal was cancelled.
 * @property periodEnd When the period paid for ends, in epoch milliseconds: the last day of
 * premium once cancelled.
 * @property periodEndText [periodEnd] written by the backend for the languages and time zone the
 * app sent ("31 de dezembro de 2026"): the apps show it as it is.
 */
@Serializable
data class BillingSubscriptionResponse(
    val source: String? = null,
    val renews: Boolean = false,
    val periodEnd: Long? = null,
    val periodEndText: String? = null,
) {
    companion object {
        const val STRIPE = "stripe"
        const val GOOGLE_PLAY = "google_play"
        const val APP_STORE = "app_store"
    }
}
