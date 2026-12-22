package io.writeopia.sdk.serialization.response

import io.writeopia.sdk.serialization.data.WebPresentationContentApi
import kotlinx.serialization.Serializable

/**
 * The texts of a presentation (`GET .../web-presentation/{id}/content`), or the answer to their
 * update (`PUT`, with the [presentation] republished at the same link). [editable] is false for a
 * page without a content block (written by Claude Code, or made before editing existed): it can't
 * be edited in the app.
 */
@Serializable
data class WebPresentationContentResponse(
    val editable: Boolean = false,
    val content: WebPresentationContentApi? = null,
    val presentation: WebPresentationApi? = null,
    val error: String? = null,
)
