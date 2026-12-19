@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.workspaceassistant

import io.writeopia.api.core.workspaces.service.WorkspaceService
import io.writeopia.api.documents.documents.TutorialsService
import io.writeopia.api.documents.documents.repository.saveDocument
import io.writeopia.api.documents.documents.repository.saveFolder
import io.writeopia.app.dto.ai.WorkspaceStructure
import io.writeopia.connection.logger
import io.writeopia.sdk.models.id.GenerateId
import io.writeopia.sql.WriteopiaDbBackend
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * Creates the workspace the interview proposed: the workspace with its owner, the "Tutorials"
 * folder with the tutorials of Writeopia, then the folders and documents of [WorkspaceStructure]
 * (cleaned up by [WorkspaceStructureRules] again, since a client sent it back).
 */
class WorkspaceFromInterviewService(private val writeopiaDb: WriteopiaDbBackend) {

    /** The id of the new workspace. */
    suspend fun create(userId: String, name: String, structure: WorkspaceStructure): String {
        val workspaceId = GenerateId.generate()
        val now = Clock.System.now()

        WorkspaceService.createWorkspaceWithOwner(
            workspaceId = workspaceId,
            workspaceName = name,
            userId = userId,
            writeopiaDb = writeopiaDb,
        )

        val tutorials = WorkspaceStructureBuilder.tutorialsFolder(workspaceId, now)
        val built = WorkspaceStructureBuilder.build(WorkspaceStructureRules.sanitize(structure), workspaceId, now)

        writeopiaDb.saveFolder(tutorials, *built.folders.toTypedArray())
        writeopiaDb.saveDocument(*built.documents.toTypedArray())

        try {
            TutorialsService.initializeTutorialsForUser(userId, workspaceId, writeopiaDb, parentId = tutorials.id)
        } catch (e: Exception) {
            // The workspace and its folders are there; tutorials can be added later
            // (POST /api/docs/workspace/{workspaceId}/tutorials/initialize).
            logger.warn("Failed to initialize tutorials for workspace {}: {}", workspaceId, e.message)
        }

        logger.info(
            "Workspace {} created from an interview: {} folders, {} documents",
            workspaceId,
            built.folders.size,
            built.documents.size,
        )
        return workspaceId
    }
}
