package io.writeopia.workspaceassistant

import io.writeopia.common.utils.persistence.daos.WorkspaceInterviewCommonDao
import kotlinx.serialization.json.Json

/** The interview of each user on the device, as JSON in the database of the platform. */
class WorkspaceInterviewRepository(private val dao: WorkspaceInterviewCommonDao) {

    private val json = Json { ignoreUnknownKeys = true }

    /** The interview of [userId], or null when there is none or it can't be read anymore. */
    suspend fun load(userId: String): WorkspaceInterviewState? =
        dao.stateJson(userId)?.let { stored ->
            runCatching { json.decodeFromString(WorkspaceInterviewState.serializer(), stored) }.getOrNull()
        }

    suspend fun save(userId: String, state: WorkspaceInterviewState) {
        dao.save(userId, json.encodeToString(WorkspaceInterviewState.serializer(), state), state.updatedAt)
    }
}
