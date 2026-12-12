package io.writeopia.api.core.billing.googleplay.dto

import kotlinx.serialization.Serializable

/** The error body of Google's APIs: `{"error":{"code":400,"errors":[{"reason":"invalidValue"}]}}`. */
@Serializable
internal data class GoogleApiErrorResponse(val error: GoogleApiError? = null)

@Serializable
internal data class GoogleApiError(val errors: List<GoogleApiErrorItem> = emptyList())

@Serializable
internal data class GoogleApiErrorItem(val reason: String? = null)
