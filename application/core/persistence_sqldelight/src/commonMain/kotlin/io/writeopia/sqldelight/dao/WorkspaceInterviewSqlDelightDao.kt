package io.writeopia.sqldelight.dao

import io.writeopia.app.sql.WorkspaceInterviewEntityQueries
import io.writeopia.common.utils.persistence.daos.WorkspaceInterviewCommonDao
import io.writeopia.sql.WriteopiaDb

/** The workspace interview of each user on SQLDelight. */
class WorkspaceInterviewSqlDelightDao(database: WriteopiaDb?) : WorkspaceInterviewCommonDao {

    private val queries: WorkspaceInterviewEntityQueries? = database?.workspaceInterviewEntityQueries

    override suspend fun stateJson(userId: String): String? =
        queries?.selectByUser(userId)?.executeAsOneOrNull()

    override suspend fun save(userId: String, stateJson: String, updatedAt: Long) {
        queries?.insert(user_id = userId, state_json = stateJson, updated_at = updatedAt)
    }

    override suspend fun delete(userId: String) {
        queries?.deleteByUser(userId)
    }
}
