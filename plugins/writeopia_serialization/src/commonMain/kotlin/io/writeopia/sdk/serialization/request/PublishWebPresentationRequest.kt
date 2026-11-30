package io.writeopia.sdk.serialization.request

import kotlinx.serialization.Serializable

/**
 * Publishes a presentation of a document written as one web page ([html], with its styles,
 * scripts and pictures inside it or linked from https addresses). The document is the one of the
 * path. With [presentationId], the page replaces that presentation's and its link stays the same.
 * [folderId] is the folder whose documents menu shows it: the top level when a new one has none,
 * unchanged when a presentation published before has none.
 */
@Serializable
data class PublishWebPresentationRequest(
    val title: String,
    val html: String,
    val presentationId: String? = null,
    val folderId: String? = null,
)
