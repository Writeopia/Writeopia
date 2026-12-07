package io.writeopia.sdk.serialization.request

import kotlinx.serialization.Serializable

/**
 * Asks the cloud AI for a presentation of the document of the path, written as one web page, and
 * publishes it. [folderId] is the folder whose documents menu shows it, the folder of the
 * document when null. [model] picks the AI model, the backend's default when null.
 */
@Serializable
data class GenerateWebPresentationRequest(
    val folderId: String? = null,
    val model: String? = null,
)
