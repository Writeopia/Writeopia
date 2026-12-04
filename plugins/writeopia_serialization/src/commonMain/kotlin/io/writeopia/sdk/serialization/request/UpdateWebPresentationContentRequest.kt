package io.writeopia.sdk.serialization.request

import io.writeopia.sdk.serialization.data.WebPresentationContentApi
import kotlinx.serialization.Serializable

/**
 * New texts for a presentation (`PUT .../web-presentation/{id}/content`): the same slides and
 * fields as the content read from it, in the same order; only the texts may differ.
 */
@Serializable
data class UpdateWebPresentationContentRequest(
    val content: WebPresentationContentApi,
)
