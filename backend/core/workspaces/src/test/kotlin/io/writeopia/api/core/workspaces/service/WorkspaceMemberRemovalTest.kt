package io.writeopia.api.core.workspaces.service

import io.writeopia.api.core.auth.models.UserStatus
import io.writeopia.api.core.auth.repository.insertUser
import io.writeopia.api.core.workspaces.configureTestPersistence
import io.writeopia.api.core.workspaces.service.WorkspaceService.RemoveMemberResult
import io.writeopia.sdk.models.workspace.Role
import io.writeopia.sql.WriteopiaDbBackend
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class WorkspaceMemberRemovalTest {

    private lateinit var db: WriteopiaDbBackend
    private val adminId = "admin-${UUID.randomUUID()}"
    private val editorId = "editor-${UUID.randomUUID()}"
    private val otherEditorId = "other-editor-${UUID.randomUUID()}"
    private val outsiderId = "outsider-${UUID.randomUUID()}"
    private val workspaceId = "workspace-${UUID.randomUUID()}"

    @BeforeTest
    fun setUp() {
        db = configureTestPersistence()

        listOf(adminId, editorId, otherEditorId, outsiderId).forEach { id ->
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

        db.workspaceEntityQueries.insert(id = workspaceId, name = "Team", icon = null, icon_tint = null)
        db.workspaceToUserQueries.insertWorkspaceToUser(workspaceId, adminId, Role.ADMIN.value)
        db.workspaceToUserQueries.insertWorkspaceToUser(workspaceId, editorId, Role.EDITOR.value)
        db.workspaceToUserQueries.insertWorkspaceToUser(workspaceId, otherEditorId, Role.EDITOR.value)
    }

    @AfterTest
    fun tearDown() {
        db.workspaceToUserQueries.deleteByWorkspaceId(workspaceId)
        db.workspaceEntityQueries.delete(workspaceId)
        listOf(adminId, editorId, otherEditorId, outsiderId).forEach { db.userEntityQueries.deleteUser(it) }
    }

    private fun role(userId: String) =
        db.workspaceToUserQueries.getUserRoleInWorkspace(workspaceId, userId).executeAsOneOrNull()

    @Test
    fun `an admin removes a member`() {
        assertEquals(RemoveMemberResult.Removed, WorkspaceService.removeMember(adminId, editorId, workspaceId, db))
        assertNull(role(editorId))
    }

    @Test
    fun `a member who is not an admin can't remove another member`() {
        assertEquals(RemoveMemberResult.Forbidden, WorkspaceService.removeMember(editorId, otherEditorId, workspaceId, db))
        assertEquals(RemoveMemberResult.Forbidden, WorkspaceService.removeMember(editorId, adminId, workspaceId, db))
        assertNotNull(role(otherEditorId))
        assertNotNull(role(adminId))
    }

    @Test
    fun `someone outside the workspace can't remove anyone`() {
        assertEquals(RemoveMemberResult.Forbidden, WorkspaceService.removeMember(outsiderId, editorId, workspaceId, db))
        assertNotNull(role(editorId))
    }

    @Test
    fun `a member may leave the workspace`() {
        assertEquals(RemoveMemberResult.Removed, WorkspaceService.removeMember(editorId, editorId, workspaceId, db))
        assertNull(role(editorId))
    }

    @Test
    fun `the last admin can't be removed, not even by leaving`() {
        assertEquals(RemoveMemberResult.LastAdmin, WorkspaceService.removeMember(adminId, adminId, workspaceId, db))
        assertEquals(Role.ADMIN.value, role(adminId))
    }

    @Test
    fun `an admin may leave when another admin stays`() {
        db.workspaceToUserQueries.changeRole(Role.ADMIN.value, workspaceId, editorId)

        assertEquals(RemoveMemberResult.Removed, WorkspaceService.removeMember(adminId, adminId, workspaceId, db))
        assertNull(role(adminId))
    }

    @Test
    fun `removing someone who isn't a member is reported`() {
        assertEquals(RemoveMemberResult.NotMember, WorkspaceService.removeMember(adminId, outsiderId, workspaceId, db))
    }

    @Test
    fun `nobody is removed from a workspace being deleted`() {
        db.workspaceEntityQueries.setStatusDeletionPending(workspaceId)

        assertEquals(RemoveMemberResult.Forbidden, WorkspaceService.removeMember(adminId, editorId, workspaceId, db))
        assertEquals(RemoveMemberResult.Forbidden, WorkspaceService.removeMember(editorId, editorId, workspaceId, db))
        assertNotNull(role(editorId))
    }
}
