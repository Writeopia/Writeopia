package io.writeopia.workspaceassistant

import io.writeopia.common.utils.persistence.daos.WorkspaceInterviewCommonDao

/** Where there is no database (the web, tests): kept while the app runs. */
class InMemoryWorkspaceInterviewDao : WorkspaceInterviewCommonDao {
    private val states = mutableMapOf<String, String>()

    override suspend fun stateJson(userId: String): String? = states[userId]

    override suspend fun save(userId: String, stateJson: String, updatedAt: Long) {
        states[userId] = stateJson
    }

    override suspend fun delete(userId: String) {
        states.remove(userId)
    }
}
