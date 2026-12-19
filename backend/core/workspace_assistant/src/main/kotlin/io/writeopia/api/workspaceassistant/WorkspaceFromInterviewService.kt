@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.workspaceassistant

import io.writeopia.api.core.workspaces.service.WorkspaceService
import io.writeopia.api.documents.documents.TutorialsService
import io.writeopia.api.documents.documents.repository.saveDocument
import io.writeopia.api.documents.documents.repository.insertNewFolders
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
 *
 * All of it in one transaction: a failure leaves nothing behind, so trying again never leaves
 * a half-made workspace (nor a Tutorials folder without its tutorials). [beforeCommit] lets
 * tests fail it at the last moment.
 */
class WorkspaceFromInterviewService(
    private val writeopiaDb: WriteopiaDbBackend,
    private val beforeCommit: (workspaceId: String) -> Unit = {},
) {

    /** The id of the new workspace. */
    fun create(userId: String, name: String, structure: WorkspaceStructure): String {
        val workspaceId = GenerateId.generate()
        val now = Clock.System.now()
        val tutorials = WorkspaceStructureBuilder.tutorialsFolder(workspaceId, now)
        val built = WorkspaceStructureBuilder.build(WorkspaceStructureRules.sanitize(structure), workspaceId, now)

        writeopiaDb.transaction {
            WorkspaceService.createWorkspaceWithOwner(
                workspaceId = workspaceId,
                workspaceName = name,
                userId = userId,
                writeopiaDb = writeopiaDb,
            )
            writeopiaDb.insertNewFolders(tutorials, *built.folders.toTypedArray())
            writeopiaDb.saveDocument(*built.documents.toTypedArray())
            TutorialsService.initializeTutorialsForUser(userId, workspaceId, writeopiaDb, parentId = tutorials.id)
            beforeCommit(workspaceId)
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
