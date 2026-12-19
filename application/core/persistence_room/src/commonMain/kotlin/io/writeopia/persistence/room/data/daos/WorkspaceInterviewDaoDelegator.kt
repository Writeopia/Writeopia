package io.writeopia.persistence.room.data.daos

import io.writeopia.common.utils.persistence.daos.WorkspaceInterviewCommonDao
import io.writeopia.persistence.room.data.entities.WorkspaceInterviewRoomEntity

class WorkspaceInterviewDaoDelegator(
    private val delegate: WorkspaceInterviewRoomDao
) : WorkspaceInterviewCommonDao {

    override suspend fun stateJson(userId: String): String? = delegate.stateJson(userId)

    override suspend fun save(userId: String, stateJson: String, updatedAt: Long) {
        delegate.upsert(WorkspaceInterviewRoomEntity(userId, stateJson, updatedAt))
    }

    override suspend fun delete(userId: String) {
        delegate.delete(userId)
    }
}
