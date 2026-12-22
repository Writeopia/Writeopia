package io.writeopia.sdk.serialization.response

import kotlinx.serialization.Serializable

/** Who may open an item (a presentation). */
@Serializable
data class ItemAccessResponse(
    /** [VISIBILITY_WORKSPACE] or [VISIBILITY_PUBLIC]. */
    val visibility: String = VISIBILITY_WORKSPACE,
    /**
     * What "Copy link" copies: the public link of a public item, else the page of the webapp that
     * opens it for the members and for [people].
     */
    val link: String = "",
    /** The people outside the workspace it was shared with. */
    val people: List<ItemAccessPersonApi> = emptyList(),
    val error: String? = null,
) {
    companion object {
        const val VISIBILITY_WORKSPACE = "workspace"
        const val VISIBILITY_PUBLIC = "public"
    }
}

@Serializable
data class ItemAccessPersonApi(
    val id: String,
    val email: String,
    val createdAt: Long,
)

/** A presentation opened by someone it was shared with, or by a member. */
@Serializable
data class SharedPresentationResponse(
    val id: String = "",
    val title: String = "",
    /** The name of who shared it; null when the person needed no invitation to open it. */
    val sharedBy: String? = null,
    /** Where the page is: the public link, or a temporary one that must not be stored. */
    val url: String = "",
    val error: String? = null,
)
