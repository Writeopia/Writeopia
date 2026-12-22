package io.writeopia.sdk.serialization.response

import kotlinx.serialization.Serializable

/**
 * A presentation written as a web page, private to its workspace unless [published]. [url] is the
 * public link, empty while private: members then open it with a [WebPresentationLinkResponse].
 */
@Serializable
data class WebPresentationApi(
    val id: String,
    val documentId: String,
    /** The folder whose documents menu shows it, "root" for the top level. */
    val folderId: String = "root",
    val title: String,
    val url: String,
    val sizeBytes: Long,
    val createdAt: Long,
    val updatedAt: Long,
    /** Whether the person asking marked it as a favorite (favorites are per person). */
    val favorite: Boolean = false,
    val published: Boolean = false,
)

/**
 * Where a member of the workspace opens a presentation: the public link of a published one, a
 * temporary link for a private one (never to be stored or shared).
 */
@Serializable
data class WebPresentationLinkResponse(
    val url: String? = null,
    val error: String? = null,
)

@Serializable
data class PublishWebPresentationResponse(
    val presentation: WebPresentationApi? = null,
    val error: String? = null,
)

@Serializable
data class WebPresentationsResponse(
    val presentations: List<WebPresentationApi> = emptyList(),
)
