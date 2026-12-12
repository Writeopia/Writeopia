package io.writeopia.api.core.billing.googleplay.dto

import kotlinx.serialization.Serializable

/** An access token from the metadata server, valid for [expires_in] seconds. */
@Suppress("PropertyName")
@Serializable
internal data class MetadataTokenResponse(val access_token: String, val expires_in: Long)
