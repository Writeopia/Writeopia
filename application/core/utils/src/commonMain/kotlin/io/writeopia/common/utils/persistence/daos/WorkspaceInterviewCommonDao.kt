package io.writeopia.common.utils.persistence.daos

/**
 * The workspace interview of a user, kept on the device as JSON (`WorkspaceInterviewState` of the
 * workspace assistant), so it resumes where it was after the app is closed. One per user.
 */
interface WorkspaceInterviewCommonDao {
    suspend fun stateJson(userId: String): String?

    suspend fun save(userId: String, stateJson: String, updatedAt: Long)

    suspend fun delete(userId: String)
}
