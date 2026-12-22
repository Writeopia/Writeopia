package io.writeopia.persistence.room.data.daos

import io.writeopia.common.utils.persistence.daos.LocalWebPresentation
import io.writeopia.common.utils.persistence.daos.WebPresentationCommonDao
import io.writeopia.persistence.room.data.entities.WebPresentationRoomEntity

class WebPresentationDaoDelegator(
    private val delegate: WebPresentationRoomDao
) : WebPresentationCommonDao {

    override suspend fun byWorkspace(workspaceId: String): List<LocalWebPresentation> =
        delegate.byWorkspace(workspaceId).map { it.toModel() }

    override suspend fun upsert(presentations: List<LocalWebPresentation>) {
        delegate.upsert(presentations.map { it.toRoomEntity() })
    }

    override suspend fun delete(ids: Collection<String>) {
        if (ids.isNotEmpty()) delegate.delete(ids.toList())
    }

    private fun LocalWebPresentation.toRoomEntity() = WebPresentationRoomEntity(
        id = id,
        workspaceId = workspaceId,
        documentId = documentId,
        folderId = folderId,
        title = title,
        url = url,
        favorite = favorite,
        createdAt = createdAt,
        updatedAt = updatedAt,
        pendingFolder = pendingFolder,
        pendingFavorite = pendingFavorite,
    )

    private fun WebPresentationRoomEntity.toModel() = LocalWebPresentation(
        id = id,
        workspaceId = workspaceId,
        documentId = documentId,
        folderId = folderId,
        title = title,
        url = url,
        favorite = favorite,
        createdAt = createdAt,
        updatedAt = updatedAt,
        pendingFolder = pendingFolder,
        pendingFavorite = pendingFavorite,
    )
}
