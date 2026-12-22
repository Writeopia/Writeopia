package io.writeopia.sdk.serialization.request

import kotlinx.serialization.Serializable

/**
 * The body of `POST /api/billing/portal`, optional.
 *
 * @property returnTo [BillingCheckoutRequest.RETURN_TO_APP] for an app that opens the page in the
 * browser: the page then has no link to the web app, where the person isn't signed in. Null or
 * anything else: the page links back to the web app.
 */
@Serializable
data class BillingPortalRequest(val returnTo: String? = null)
