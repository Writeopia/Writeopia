package io.writeopia.sdk.serialization.response

import io.writeopia.sdk.serialization.data.DocumentApi
import kotlinx.serialization.Serializable

/** What the search of a workspace finds. */
@Serializable
data class SearchResponse(
    val documents: List<DocumentApi> = emptyList(),
)
