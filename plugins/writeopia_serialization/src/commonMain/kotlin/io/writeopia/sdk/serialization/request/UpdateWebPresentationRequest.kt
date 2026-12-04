package io.writeopia.sdk.serialization.request

import kotlinx.serialization.Serializable

/**
 * Changes a published presentation without sending its page again: moves it to [folderId] and/or
 * sets the [favorite] of the person asking. A null field stays as it is.
 */
@Serializable
data class UpdateWebPresentationRequest(
    val folderId: String? = null,
    val favorite: Boolean? = null,
)
