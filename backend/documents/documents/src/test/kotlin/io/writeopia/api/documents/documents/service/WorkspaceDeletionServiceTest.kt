package io.writeopia.api.documents.documents.service

import io.writeopia.api.core.auth.models.UserStatus
import io.writeopia.api.core.auth.repository.insertUser
import io.writeopia.api.documents.documents.configureTestPersistence
import io.writeopia.api.documents.webpresentation.DebugWebPresentationStorage
import io.writeopia.sdk.models.workspace.Role
import io.writeopia.sql.WriteopiaDbBackend
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class WorkspaceDeletionServiceTest {

    private lateinit var db: WriteopiaDbBackend
    private val adminId = "admin-${UUID.randomUUID()}"
    private val editorId = "editor-${UUID.randomUUID()}"
    private val workspaceId = "workspace-${UUID.randomUUID()}"
    private val otherWorkspaceId = "workspace-other-${UUID.randomUUID()}"
    private val documentId = "document-${UUID.randomUUID()}"
    private val otherDocumentId = "document-other-${UUID.randomUUID()}"

    @BeforeTest
    fun setUp() {
        db = configureTestPersistence()

        listOf(adminId, editorId).forEach { id ->
            db.insertUser(
                id = id,
                name = "User",
                username = "user_${UUID.randomUUID()}",
                email = "user-${UUID.randomUUID()}@example.com",
                password = "p",
                salt = "s",
                status = UserStatus.ACTIVE,
            )
        }

        db.workspaceEntityQueries.insert(id = workspaceId, name = "Doomed", icon = null, icon_tint = null)
        db.workspaceToUserQueries.insertWorkspaceToUser(workspaceId, adminId, Role.ADMIN.value)
        db.workspaceToUserQueries.insertWorkspaceToUser(workspaceId, editorId, Role.EDITOR.value)
        insertDocument(documentId, workspaceId)

        db.workspaceEntityQueries.insert(id = otherWorkspaceId, name = "Kept", icon = null, icon_tint = null)
        db.workspaceToUserQueries.insertWorkspaceToUser(otherWorkspaceId, adminId, Role.ADMIN.value)
        insertDocument(otherDocumentId, otherWorkspaceId)
    }

    @AfterTest
    fun tearDown() {
        listOf(workspaceId, otherWorkspaceId).forEach { id ->
            db.documentEntityQueries.hardDeleteByWorkspaceId(id)
            db.workspaceToUserQueries.deleteByWorkspaceId(id)
            db.workspaceEntityQueries.delete(id)
        }
        db.userEntityQueries.deleteUser(adminId)
        db.userEntityQueries.deleteUser(editorId)
    }

    @Test
    fun `an admin deletes the workspace with its content and pages, other workspaces stay`() = runTest {
        val pages = DebugWebPresentationStorage(baseUrl = "http://test")
        pages.store(workspaceId, "page", "<html></html>".toByteArray())
        pages.publish(workspaceId, "page", "<html></html>".toByteArray())
        pages.store(otherWorkspaceId, "other-page", "<html></html>".toByteArray())

        val result = WorkspaceDeletionService.deleteWorkspace(adminId, workspaceId, db, null, pages)

        assertEquals(WorkspaceDeletionService.Result.Deleted, result)
        assertNull(db.workspaceEntityQueries.getWorkspaceById(workspaceId).executeAsOneOrNull())
        assertTrue(db.documentEntityQueries.selectAllIdsByWorkspaceId(workspaceId).executeAsList().isEmpty())
        assertNull(db.workspaceToUserQueries.getUserRoleInWorkspace(workspaceId, editorId).executeAsOneOrNull())
        assertNull(pages.read(workspaceId, "page"))
        assertNull(pages.publicPage("page"))

        assertNotNull(db.workspaceEntityQueries.getWorkspaceById(otherWorkspaceId).executeAsOneOrNull())
        assertEquals(
            listOf(otherDocumentId),
            db.documentEntityQueries.selectAllIdsByWorkspaceId(otherWorkspaceId).executeAsList()
        )
        assertNotNull(pages.read(otherWorkspaceId, "other-page"))
    }

    @Test
    fun `a member who is not an admin can't delete the workspace`() = runTest {
        val result = WorkspaceDeletionService.deleteWorkspace(editorId, workspaceId, db, null, null)

        assertEquals(WorkspaceDeletionService.Result.Forbidden, result)
        assertNotNull(db.workspaceEntityQueries.getWorkspaceById(workspaceId).executeAsOneOrNull())
    }

    @Test
    fun `a deletion left half way can be asked for again`() = runTest {
        db.workspaceEntityQueries.setStatusDeletionPending(workspaceId)

        val result = WorkspaceDeletionService.deleteWorkspace(adminId, workspaceId, db, null, null)

        assertEquals(WorkspaceDeletionService.Result.Deleted, result)
        assertNull(db.workspaceEntityQueries.getWorkspaceById(workspaceId).executeAsOneOrNull())
    }

    @Test
    fun `any member may finish a deletion an admin started, so it never stays half way`() = runTest {
        db.workspaceEntityQueries.setStatusDeletionPending(workspaceId)

        val result = WorkspaceDeletionService.deleteWorkspace(editorId, workspaceId, db, null, null)

        assertEquals(WorkspaceDeletionService.Result.Deleted, result)
        assertNull(db.workspaceEntityQueries.getWorkspaceById(workspaceId).executeAsOneOrNull())
    }

    @Test
    fun `an admin demoted before asking can't start the deletion`() = runTest {
        db.workspaceToUserQueries.changeRole(Role.EDITOR.value, workspaceId, adminId)

        val result = WorkspaceDeletionService.deleteWorkspace(adminId, workspaceId, db, null, null)

        assertEquals(WorkspaceDeletionService.Result.Forbidden, result)
        assertEquals("ACTIVE", db.workspaceEntityQueries.selectStatus(workspaceId).executeAsOneOrNull())
    }

    @Test
    fun `someone outside the workspace can't finish a pending deletion`() = runTest {
        db.workspaceEntityQueries.setStatusDeletionPending(workspaceId)

        val result = WorkspaceDeletionService.deleteWorkspace("stranger", workspaceId, db, null, null)

        assertEquals(WorkspaceDeletionService.Result.Forbidden, result)
        assertNotNull(db.workspaceEntityQueries.getWorkspaceById(workspaceId).executeAsOneOrNull())
    }

    @Test
    fun `the embeddings cleanup finds no tables and the deletion still completes`() = runTest {
        // The test database has no pgvector tables: the store looks for them at the deletion.
        val cleanup = io.writeopia.api.embeddings.EmbeddingsSetup.cleanupStore(
            io.writeopia.databse.HikariCp.driver(debugMode = true)
        )

        val result = WorkspaceDeletionService.deleteWorkspace(adminId, workspaceId, db, cleanup, null)

        assertEquals(WorkspaceDeletionService.Result.Deleted, result)
        assertNull(db.workspaceEntityQueries.getWorkspaceById(workspaceId).executeAsOneOrNull())
    }

    private fun insertDocument(id: String, workspace: String) {
        db.documentEntityQueries.insert(
            id = id,
            title = "Doc",
            created_at = 0,
            last_updated_at = 0,
            last_synced = 0,
            workspace_id = workspace,
            favorite = false,
            parent_document_id = "",
            icon = null,
            icon_tint = null,
            is_locked = false,
            company_id = null,
            deleted = false,
            published = false,
        )
    }
}
