package io.writeopia.sdk.serialization.request

import kotlinx.serialization.Serializable

/** Shares an item (a presentation) with the person of this [email], who may only view it. */
@Serializable
data class ShareItemRequest(val email: String)
