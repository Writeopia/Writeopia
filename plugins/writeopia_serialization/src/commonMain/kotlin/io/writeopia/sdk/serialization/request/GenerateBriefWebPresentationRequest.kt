package io.writeopia.sdk.serialization.request

import kotlinx.serialization.Serializable

/**
 * Asks the cloud AI for a presentation made from a [brief] (what the presentation assistant
 * learned), not from a document, written as one web page and published in [folderId] (the top
 * level when null).
 */
@Serializable
data class GenerateBriefWebPresentationRequest(
    val title: String,
    val brief: String,
    val folderId: String? = null,
)
