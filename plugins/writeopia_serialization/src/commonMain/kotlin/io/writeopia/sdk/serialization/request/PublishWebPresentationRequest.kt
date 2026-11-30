package io.writeopia.sdk.serialization.request

import kotlinx.serialization.Serializable

/**
 * Publishes a presentation of a document written as one web page ([html], with its styles,
 * scripts and pictures inside it or linked from https addresses). The document is the one of the
 * path. With [presentationId], the page replaces that presentation's and its link stays the same.
 */
@Serializable
data class PublishWebPresentationRequest(
    val title: String,
    val html: String,
    val presentationId: String? = null,
)
