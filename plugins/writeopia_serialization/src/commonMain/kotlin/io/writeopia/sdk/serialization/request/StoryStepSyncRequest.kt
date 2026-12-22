package io.writeopia.sdk.serialization.request

import io.writeopia.sdk.serialization.data.DocumentApi
import io.writeopia.sdk.serialization.data.StoryStepApi
import kotlinx.serialization.Serializable

/**
 * Request payload for syncing StorySteps between client and backend.
 *
 * @param documentId The ID of the document being synced.
 * @param workspaceId The ID of the workspace containing the document.
 * @param lastSyncTimestamp The client's last sync timestamp (epoch milliseconds).
 * @param requestTimestamp A single timestamp for the entire request (epoch milliseconds).
 * @param changes List of StoryStep changes to sync.
 * @param deletions List of StoryStep IDs that were deleted.
 * @param document The document's metadata (folder, title, icon...), without content. The steps
 * may reach the backend before the document itself does (the editor sends them as they are
 * typed): the backend then makes the document from this, in its folder, instead of at the top
 * level. It is never used to change a document the backend already has: the metadata travels
 * through the document sync, with its own timestamps. Null from older clients.
 */
@Serializable
data class StoryStepSyncRequest(
    val documentId: String,
    val workspaceId: String,
    val lastSyncTimestamp: Long,
    val requestTimestamp: Long,
    val changes: List<StoryStepChangeApi>,
    val deletions: List<String>,
    val document: DocumentApi? = null,
)

/**
 * Represents a single StoryStep change in a sync request.
 *
 * @param storyStep The StoryStep data.
 * @param position The position of the StoryStep in the document.
 */
@Serializable
data class StoryStepChangeApi(
    val storyStep: StoryStepApi,
    val position: String
)
