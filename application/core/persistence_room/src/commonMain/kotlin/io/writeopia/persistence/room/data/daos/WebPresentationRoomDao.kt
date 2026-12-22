package io.writeopia.persistence.room.data.daos

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import io.writeopia.persistence.room.data.entities.WEB_PRESENTATION_ENTITY
import io.writeopia.persistence.room.data.entities.WebPresentationRoomEntity

@Dao
interface WebPresentationRoomDao {

    @Query("SELECT * FROM $WEB_PRESENTATION_ENTITY WHERE workspace_id = :workspaceId")
    suspend fun byWorkspace(workspaceId: String): List<WebPresentationRoomEntity>

    @Upsert
    suspend fun upsert(presentations: List<WebPresentationRoomEntity>)

    @Query("DELETE FROM $WEB_PRESENTATION_ENTITY WHERE id IN (:ids)")
    suspend fun delete(ids: List<String>)
}
