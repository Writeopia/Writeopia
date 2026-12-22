package io.writeopia.common.utils.persistence.daos

/**
 * The local copy of a presentation Claude Code published: what the documents menu needs to show
 * and open its card offline, never the page itself. [pendingFolder] / [pendingFavorite]: changed
 * on this device and not yet sent to the backend.
 */
data class LocalWebPresentation(
    val id: String,
    val workspaceId: String,
    val documentId: String,
    val folderId: String,
    val title: String,
    val url: String,
    val favorite: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    val pendingFolder: Boolean = false,
    val pendingFavorite: Boolean = false,
)

/** The local copies of the published presentations, as the app sees them across Room and SQLDelight. */
interface WebPresentationCommonDao {
    suspend fun byWorkspace(workspaceId: String): List<LocalWebPresentation>

    suspend fun upsert(presentations: List<LocalWebPresentation>)

    suspend fun delete(ids: Collection<String>)
}
