package io.writeopia.api.documents.webpresentation

import io.writeopia.api.documents.access.ItemType
import io.writeopia.databse.transactionReadCommitted
import io.writeopia.sdk.serialization.response.WebPresentationApi
import io.writeopia.sql.WriteopiaDbBackend
import io.writeopia.sql.Web_presentation_entity

internal fun WriteopiaDbBackend.saveWebPresentation(presentation: WebPresentationRow) {
    webPresentationEntityQueries.insert(
        id = presentation.id,
        document_id = presentation.documentId,
        workspace_id = presentation.workspaceId,
        folder_id = presentation.folderId,
        user_id = presentation.userId,
        title = presentation.title,
        url = presentation.url,
        size_bytes = presentation.sizeBytes,
        created_at = presentation.createdAt,
        updated_at = presentation.updatedAt,
    )
}

/**
 * The new page of a presentation made before. False when its row is gone (deleted
 * meanwhile): nothing is written then.
 */
internal suspend fun WriteopiaDbBackend.updateWebPresentationPage(presentation: WebPresentationRow): Boolean =
    webPresentationEntityQueries.updatePage(
        folder_id = presentation.folderId,
        user_id = presentation.userId,
        title = presentation.title,
        url = presentation.url,
        size_bytes = presentation.sizeBytes,
        updated_at = presentation.updatedAt,
        id = presentation.id,
        workspace_id = presentation.workspaceId,
    ).await() > 0

/**
 * Whether [workspaceId] is being deleted, or is gone. A workspace without a row counts as gone
 * only outside [debug] mode, where the workspaces aren't made.
 */
internal fun WriteopiaDbBackend.isWorkspaceClosed(workspaceId: String, debug: Boolean): Boolean =
    when (workspaceEntityQueries.selectStatus(workspaceId).executeAsOneOrNull()) {
        null -> !debug
        "DELETION_PENDING" -> true
        else -> false
    }

internal fun WriteopiaDbBackend.webPresentation(id: String, workspaceId: String): WebPresentationRow? =
    webPresentationEntityQueries.selectById(id, workspaceId).executeAsOneOrNull()?.toRow()

/** A published presentation, whatever its workspace: for the public link. Null while private. */
internal fun WriteopiaDbBackend.publicWebPresentation(id: String): WebPresentationRow? =
    webPresentationEntityQueries.selectPublicById(id).executeAsOneOrNull()?.toRow()

/** A presentation, whatever its workspace: the caller must check who asks. */
internal fun WriteopiaDbBackend.webPresentationOfAnyWorkspace(id: String): WebPresentationRow? =
    webPresentationEntityQueries.selectByIdOfAnyWorkspace(id).executeAsOneOrNull()?.toRow()

internal fun WriteopiaDbBackend.webPresentationsOf(workspaceId: String, documentId: String): List<WebPresentationRow> =
    webPresentationEntityQueries.selectByDocumentId(workspaceId, documentId).executeAsList().map { it.toRow() }

internal fun WriteopiaDbBackend.webPresentationsOfWorkspace(workspaceId: String): List<WebPresentationRow> =
    webPresentationEntityQueries.selectByWorkspaceId(workspaceId).executeAsList().map { it.toRow() }

internal fun WriteopiaDbBackend.deleteWebPresentation(id: String, workspaceId: String) {
    transactionReadCommitted {
        // Takes turns with a share (ItemAccessService): one before it is deleted here, one after it is refused.
        workspaceEntityQueries.lockWorkspace(workspaceId).executeAsOneOrNull()
        userPresentationFavoriteEntityQueries.deleteByPresentation(id)
        itemAccessEntityQueries.deleteByItem(ItemType.PRESENTATION.value, id, workspaceId)
        webPresentationEntityQueries.deleteById(id, workspaceId)
    }
}

internal suspend fun WriteopiaDbBackend.setWebPresentationPublished(id: String, workspaceId: String, published: Boolean): Boolean =
    webPresentationEntityQueries.setPublished(published, id, workspaceId).await() > 0

internal fun WriteopiaDbBackend.moveWebPresentation(id: String, workspaceId: String, folderId: String) {
    webPresentationEntityQueries.updateFolder(folderId, id, workspaceId)
}

/** The presentations [userId] marked as favorites in [workspaceId]. */
internal fun WriteopiaDbBackend.favoritePresentationIds(userId: String, workspaceId: String): Set<String> =
    userPresentationFavoriteEntityQueries.selectByUserAndWorkspace(userId, workspaceId).executeAsList().toSet()

internal fun WriteopiaDbBackend.setPresentationFavorite(
    userId: String,
    presentationId: String,
    workspaceId: String,
    favorite: Boolean,
    now: Long,
) {
    if (favorite) {
        userPresentationFavoriteEntityQueries.insert(userId, presentationId, workspaceId, now)
    } else {
        userPresentationFavoriteEntityQueries.delete(userId, presentationId)
    }
}

data class WebPresentationRow(
    val id: String,
    val documentId: String,
    val workspaceId: String,
    val folderId: String,
    val userId: String,
    val title: String,
    /** The public link, which only works while [published]. */
    val url: String,
    val sizeBytes: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val published: Boolean = false,
) {
    fun toApi(favorite: Boolean = false) = WebPresentationApi(
        id = id,
        documentId = documentId,
        folderId = folderId,
        title = title,
        url = if (published) url else "",
        sizeBytes = sizeBytes,
        createdAt = createdAt,
        updatedAt = updatedAt,
        favorite = favorite,
        published = published,
    )
}

private fun Web_presentation_entity.toRow() = WebPresentationRow(
    id = id,
    documentId = document_id,
    workspaceId = workspace_id,
    folderId = folder_id,
    userId = user_id,
    title = title,
    url = url,
    sizeBytes = size_bytes,
    createdAt = created_at,
    updatedAt = updated_at,
    published = published,
)
