package io.writeopia.api.core.workspaces.service

import io.writeopia.api.core.auth.models.UserStatus
import io.writeopia.api.core.auth.repository.insertUser
import io.writeopia.api.core.workspaces.configureTestPersistence
import io.writeopia.api.core.workspaces.models.AddUserResult
import io.writeopia.api.core.workspaces.service.WorkspaceService.ChangeRoleResult
import io.writeopia.api.core.workspaces.service.WorkspaceService.RemoveMemberResult
import io.writeopia.sdk.models.workspace.Role
import io.writeopia.sql.WriteopiaDbBackend
import java.util.UUID
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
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
    private val emails = mutableMapOf<String, String>()
    private val usernames = mutableMapOf<String, String>()

    @BeforeTest
    fun setUp() {
        db = configureTestPersistence()

        listOf(adminId, editorId, otherEditorId, outsiderId).forEach { id ->
            db.insertUser(
                id = id,
                name = "User",
                username = "user_${UUID.randomUUID()}".also { usernames[id] = it },
                email = "user-${UUID.randomUUID()}@example.com".also { emails[id] = it },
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

    @Test
    fun `an admin changes the role of a member`() {
        assertEquals(
            ChangeRoleResult.Changed,
            WorkspaceService.changeMemberRole(adminId, editorId, workspaceId, Role.ADMIN.value, db)
        )
        assertEquals(Role.ADMIN.value, role(editorId))
    }

    @Test
    fun `a member who is not an admin can't change roles`() {
        assertEquals(
            ChangeRoleResult.Forbidden,
            WorkspaceService.changeMemberRole(editorId, editorId, workspaceId, Role.ADMIN.value, db)
        )
        assertEquals(Role.EDITOR.value, role(editorId))
    }

    @Test
    fun `the last admin can't be demoted`() {
        assertEquals(
            ChangeRoleResult.LastAdmin,
            WorkspaceService.changeMemberRole(adminId, adminId, workspaceId, Role.EDITOR.value, db)
        )
        assertEquals(Role.ADMIN.value, role(adminId))
    }

    @Test
    fun `changing the role of someone who isn't a member is reported`() {
        assertEquals(
            ChangeRoleResult.NotMember,
            WorkspaceService.changeMemberRole(adminId, outsiderId, workspaceId, Role.ADMIN.value, db)
        )
    }

    @Test
    fun `two admins demoting each other at once leave one admin`() {
        db.workspaceToUserQueries.changeRole(Role.ADMIN.value, workspaceId, editorId)
        val start = CountDownLatch(1)
        val results = arrayOfNulls<ChangeRoleResult>(2)

        val threads = listOf(adminId to editorId, editorId to adminId).mapIndexed { index, (requester, target) ->
            thread {
                start.await()
                results[index] = WorkspaceService.changeMemberRole(requester, target, workspaceId, Role.EDITOR.value, db)
            }
        }
        start.countDown()
        threads.forEach { it.join() }

        assertEquals(
            setOf(ChangeRoleResult.Changed, ChangeRoleResult.Forbidden),
            results.toSet(),
            "the second one to run is no longer an admin"
        )
        assertEquals(1L, db.workspaceToUserQueries.countAdminsInWorkspace(workspaceId).executeAsOne())
    }

    @Test
    fun `the last admin can't demote themselves by adding themselves again by email`() {
        val result = WorkspaceService.addUserToWorkspaceSecure(
            username = emails.getValue(adminId),
            workspaceId = workspaceId,
            role = Role.EDITOR.value,
            writeopiaDb = db
        )

        assertEquals(AddUserResult.USER_ALREADY_IN_WORKSPACE, result)
        assertEquals(Role.ADMIN.value, role(adminId))
    }

    @Test
    fun `adding a member never changes the role of one already there`() {
        val result = WorkspaceService.addUserToWorkspaceSecure(
            username = emails.getValue(editorId),
            workspaceId = workspaceId,
            role = Role.ADMIN.value,
            writeopiaDb = db
        )

        assertEquals(AddUserResult.USER_ALREADY_IN_WORKSPACE, result)
        assertEquals(Role.EDITOR.value, role(editorId))
    }

    @Test
    fun `a new member is added with the role in its stored form`() {
        val result = WorkspaceService.addUserToWorkspaceSecure(
            username = usernames.getValue(outsiderId),
            workspaceId = workspaceId,
            role = "editor",
            writeopiaDb = db
        )

        assertEquals(AddUserResult.SUCCESS, result)
        assertEquals(Role.EDITOR.value, role(outsiderId))
    }

    @Test
    fun `the native app's member role is stored as editor`() {
        val result = WorkspaceService.addUserToWorkspaceSecure(
            username = usernames.getValue(outsiderId),
            workspaceId = workspaceId,
            role = "USER",
            writeopiaDb = db
        )

        assertEquals(AddUserResult.SUCCESS, result)
        assertEquals(Role.EDITOR.value, role(outsiderId))
    }

    @Test
    fun `an unknown role is refused when adding`() {
        val result = WorkspaceService.addUserToWorkspaceSecure(
            username = usernames.getValue(outsiderId),
            workspaceId = workspaceId,
            role = "OWNER",
            writeopiaDb = db
        )

        assertEquals(AddUserResult.INVALID_ROLE, result)
        assertNull(role(outsiderId))
    }

    @Test
    fun `the last admin changing their role to admin in another case stays an admin`() {
        val result = WorkspaceService.changeMemberRole(adminId, adminId, workspaceId, "admin", db)

        assertEquals(ChangeRoleResult.Changed, result)
        assertEquals(Role.ADMIN.value, role(adminId))
        assertEquals(1L, db.workspaceToUserQueries.countAdminsInWorkspace(workspaceId).executeAsOne())
    }

    @Test
    fun `an unknown role is refused when changing a role`() {
        assertEquals(
            ChangeRoleResult.InvalidRole,
            WorkspaceService.changeMemberRole(adminId, adminId, workspaceId, "OWNER", db)
        )
        assertEquals(Role.ADMIN.value, role(adminId))
    }

    @Test
    fun `the admin-key route can't demote the last admin`() {
        val result = WorkspaceService.addUserToWorkspaceAdmin(
            username = usernames.getValue(adminId),
            workspaceId = workspaceId,
            role = Role.EDITOR.value,
            writeopiaDb = db
        )

        assertEquals(AddUserResult.LAST_ADMIN, result)
        assertEquals(Role.ADMIN.value, role(adminId))
    }

    @Test
    fun `the admin-key route changes the role of a member when another admin stays`() {
        val result = WorkspaceService.addUserToWorkspaceAdmin(
            username = usernames.getValue(editorId),
            workspaceId = workspaceId,
            role = "admin",
            writeopiaDb = db
        )

        assertEquals(AddUserResult.SUCCESS, result)
        assertEquals(Role.ADMIN.value, role(editorId))
    }

    @Test
    fun `nobody is added to a workspace being deleted`() {
        db.workspaceEntityQueries.setStatusDeletionPending(workspaceId)

        val secure = WorkspaceService.addUserToWorkspaceSecure(
            username = usernames.getValue(outsiderId),
            workspaceId = workspaceId,
            role = Role.EDITOR.value,
            writeopiaDb = db
        )
        val adminKey = WorkspaceService.addUserToWorkspaceAdmin(
            username = usernames.getValue(editorId),
            workspaceId = workspaceId,
            role = Role.ADMIN.value,
            writeopiaDb = db
        )

        assertEquals(AddUserResult.WORKSPACE_DELETING, secure)
        assertEquals(AddUserResult.WORKSPACE_DELETING, adminKey)
        assertNull(role(outsiderId))
        assertEquals(Role.EDITOR.value, role(editorId))
    }

    @Test
    fun `a legacy lowercase admin row can be demoted and removed while an ADMIN stays`() {
        db.workspaceToUserQueries.insertWorkspaceToUser(workspaceId, outsiderId, "admin")

        assertEquals(
            ChangeRoleResult.Changed,
            WorkspaceService.changeMemberRole(adminId, outsiderId, workspaceId, Role.EDITOR.value, db)
        )
        assertEquals(Role.EDITOR.value, role(outsiderId))

        db.workspaceToUserQueries.insertWorkspaceToUser(workspaceId, otherEditorId, "admin")
        assertEquals(RemoveMemberResult.Removed, WorkspaceService.removeMember(adminId, otherEditorId, workspaceId, db))
        assertEquals(Role.ADMIN.value, role(adminId))
    }
}
