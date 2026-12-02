package io.writeopia.sdk.serialization.response

import kotlinx.serialization.Serializable

/** A presentation published as a web page: [url] opens it, for anyone with the link. */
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
