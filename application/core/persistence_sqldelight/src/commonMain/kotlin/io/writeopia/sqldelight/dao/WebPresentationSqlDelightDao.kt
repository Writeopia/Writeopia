package io.writeopia.sqldelight.dao

import io.writeopia.app.sql.WebPresentationEntity
import io.writeopia.app.sql.WebPresentationEntityQueries
import io.writeopia.common.utils.persistence.daos.LocalWebPresentation
import io.writeopia.common.utils.persistence.daos.WebPresentationCommonDao
import io.writeopia.sql.WriteopiaDb

/** The local copies of the published presentations on SQLDelight. */
class WebPresentationSqlDelightDao(database: WriteopiaDb?) : WebPresentationCommonDao {

    private val queries: WebPresentationEntityQueries? = database?.webPresentationEntityQueries

    override suspend fun byWorkspace(workspaceId: String): List<LocalWebPresentation> =
        queries?.selectByWorkspace(workspaceId)?.executeAsList()?.map { it.toModel() } ?: emptyList()

    override suspend fun upsert(presentations: List<LocalWebPresentation>) {
        val queries = queries ?: return
        presentations.forEach { presentation ->
            queries.insert(
                    id = presentation.id,
                    workspace_id = presentation.workspaceId,
                    document_id = presentation.documentId,
                    folder_id = presentation.folderId,
                    title = presentation.title,
                    url = presentation.url,
                    favorite = if (presentation.favorite) 1 else 0,
                    created_at = presentation.createdAt,
                    updated_at = presentation.updatedAt,
                    pending_folder = if (presentation.pendingFolder) 1 else 0,
                pending_favorite = if (presentation.pendingFavorite) 1 else 0,
            )
        }
    }

    override suspend fun delete(ids: Collection<String>) {
        val queries = queries ?: return
        ids.forEach { id -> queries.deleteById(id) }
    }
}

private fun WebPresentationEntity.toModel() = LocalWebPresentation(
    id = id,
    workspaceId = workspace_id,
    documentId = document_id,
    folderId = folder_id,
    title = title,
    url = url,
    favorite = favorite != 0L,
    createdAt = created_at,
    updatedAt = updated_at,
    pendingFolder = pending_folder != 0L,
    pendingFavorite = pending_favorite != 0L,
)
