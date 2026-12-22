package io.writeopia.persistence.room.data.daos

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import io.writeopia.persistence.room.data.entities.WorkspaceEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkspaceDao {

    @Query("SELECT * FROM workspace_entity WHERE id = :id LIMIT 1")
    suspend fun getWorkspaceById(id: String): WorkspaceEntity?

    @Query("SELECT * FROM workspace_entity WHERE selected = 1 LIMIT 1")
    suspend fun currentWorkspace(): WorkspaceEntity?

    /** The selected workspace, again each time it changes; null when none is selected. */
    @Query("SELECT * FROM workspace_entity WHERE selected = 1 LIMIT 1")
    fun listenForCurrentWorkspace(): Flow<WorkspaceEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(workspace: WorkspaceEntity)

    @Query("UPDATE workspace_entity SET selected = 0")
    suspend fun unselectAllWorkspaces()

    @Query("UPDATE workspace_entity SET lastEventSyncAt = :lastEventSync WHERE id = :workspaceId")
    suspend fun updateLastEventSync(workspaceId: String, lastEventSync: Long)
}
