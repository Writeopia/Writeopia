package io.writeopia.sdk.serialization.request

import kotlinx.serialization.Serializable

/**
 * Changes a presentation without sending its page again: moves it to [folderId], sets the
 * [favorite] of the person asking and/or makes it public or private again ([published]). A null
 * field stays as it is.
 */
@Serializable
data class UpdateWebPresentationRequest(
    val folderId: String? = null,
    val favorite: Boolean? = null,
    val published: Boolean? = null,
)
