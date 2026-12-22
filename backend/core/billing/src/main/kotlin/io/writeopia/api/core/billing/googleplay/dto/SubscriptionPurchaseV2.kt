package io.writeopia.api.core.billing.googleplay.dto

import kotlinx.serialization.Serializable

/** What `purchases.subscriptionsv2.get` answers, with only what billing reads. */
@Serializable
internal data class SubscriptionPurchaseV2(
    val subscriptionState: String? = null,
    val acknowledgementState: String? = null,
    val linkedPurchaseToken: String? = null,
    val externalAccountIdentifiers: ExternalAccountIdentifiers? = null,
    val lineItems: List<LineItem> = emptyList(),
)

/** The obfuscated account id the app set on the purchase: the Writeopia user id. */
@Serializable
internal data class ExternalAccountIdentifiers(val obfuscatedExternalAccountId: String? = null)

@Serializable
internal data class LineItem(val productId: String? = null, val expiryTime: String? = null)
