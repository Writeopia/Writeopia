package io.writeopia.persistence.room.data.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

internal const val WORKSPACE_INTERVIEW_ENTITY: String = "WORKSPACE_INTERVIEW_ENTITY_TABLE"

/** The workspace interview of a user, as JSON. One per user. */
@Entity(tableName = WORKSPACE_INTERVIEW_ENTITY)
class WorkspaceInterviewRoomEntity(
    @PrimaryKey @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "state_json") val stateJson: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)
