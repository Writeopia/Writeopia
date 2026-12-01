package io.writeopia.sdk.serialization.request

import kotlinx.serialization.Serializable

/**
 * A slide to add to a presentation or remove from it (`POST .../web-presentation/{id}/slides`).
 * The cloud AI rewrites the page, since only it knows how the page lays out its slides; the backend
 * then checks that nothing but that slide changed.
 *
 * [action]: [ADD] or [REMOVE]. [slideId]: for [REMOVE], the slide (its id in the content); for
 * [ADD], the slide the new one goes after, null to put it first. [instruction]: for [ADD], what the
 * new slide should say; blank lets the AI choose from the document and the slides around it.
 */
@Serializable
data class EditWebPresentationSlidesRequest(
    val action: String,
    val slideId: String? = null,
    val instruction: String? = null,
) {
    companion object {
        const val ADD = "add"
        const val REMOVE = "remove"
    }
}
