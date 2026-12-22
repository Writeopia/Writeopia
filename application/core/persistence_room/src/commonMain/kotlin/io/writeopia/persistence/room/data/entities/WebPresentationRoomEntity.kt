package io.writeopia.persistence.room.data.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

internal const val WEB_PRESENTATION_ENTITY: String = "WEB_PRESENTATION_ENTITY_TABLE"

/** The local copy of a presentation Claude Code published: its card, never its page. */
@Entity(
    tableName = WEB_PRESENTATION_ENTITY,
    indices = [Index(value = ["workspace_id"])],
)
class WebPresentationRoomEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "workspace_id") val workspaceId: String,
    @ColumnInfo(name = "document_id") val documentId: String,
    @ColumnInfo(name = "folder_id") val folderId: String,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "url") val url: String,
    @ColumnInfo(name = "favorite") val favorite: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "pending_folder") val pendingFolder: Boolean,
    @ColumnInfo(name = "pending_favorite") val pendingFavorite: Boolean,
)
