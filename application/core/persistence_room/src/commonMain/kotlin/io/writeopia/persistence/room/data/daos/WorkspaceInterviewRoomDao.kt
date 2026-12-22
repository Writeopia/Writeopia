package io.writeopia.persistence.room.data.daos

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import io.writeopia.persistence.room.data.entities.WORKSPACE_INTERVIEW_ENTITY
import io.writeopia.persistence.room.data.entities.WorkspaceInterviewRoomEntity

@Dao
interface WorkspaceInterviewRoomDao {

    @Query("SELECT state_json FROM $WORKSPACE_INTERVIEW_ENTITY WHERE user_id = :userId")
    suspend fun stateJson(userId: String): String?

    @Upsert
    suspend fun upsert(entity: WorkspaceInterviewRoomEntity)

    @Query("DELETE FROM $WORKSPACE_INTERVIEW_ENTITY WHERE user_id = :userId")
    suspend fun delete(userId: String)
}
