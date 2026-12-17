package io.writeopia.api.gateway

import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.server.testing.testApplication
import io.writeopia.api.core.auth.repository.deleteUserByEmail
import io.writeopia.api.core.auth.repository.disableUserByEmail
import io.writeopia.api.core.auth.repository.enableUserByEmail
import io.writeopia.api.documents.documents.repository.deleteDocumentById
import io.writeopia.api.geteway.module
import io.writeopia.app.dto.PaginatedUserSearchResponse
import io.writeopia.app.dto.PaginatedWorkspaceUsersResponse
import io.writeopia.app.dto.SearchUserApi
import io.writeopia.app.dto.WorkspaceUserApi
import io.writeopia.app.requests.AddUserToWorkspaceRequest
import io.writeopia.databse.configurePersistence
import io.writeopia.sdk.serialization.data.DocumentApi
import io.writeopia.sdk.serialization.data.WorkspaceApi
import io.writeopia.sdk.serialization.json.SendDocumentsRequest
import io.writeopia.sdk.serialization.request.WorkspaceNameChangeRequest
import io.writeopia.sdk.serialization.request.WorkspaceRoleChangeRequest
import io.writeopia.tutorials.Tutorials
import kotlin.random.Random
import kotlin.random.nextInt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WorkspacesTest {
    private val db = configurePersistence()

    @BeforeTest
    fun setUp() {
        db.deleteUserByEmail("email@gmail.com")
    }

    @AfterTest
    fun tearDown() {
        db.deleteUserByEmail("email@gmail.com")
    }

    @Test
    fun `it should be possible to change the name of a workspace`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val email = "ws_${Random.nextInt(10000)}@test.com"
        val workspaceName1 = "workspace name"

        val response = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = workspaceName1,
                    name = "Name",
                    email = email,
                    username = email.substringBefore("@"),
                    password = "lasjbdalsdq08w9y&",
                )
            )
        }

        assertEquals(response.status, HttpStatusCode.Created)

        val getWorkspaceResponse = client.get("/api/workspace/user/email/$email") {
            contentType(ContentType.Application.Json)
        }

        val workspace1 = getWorkspaceResponse.body<List<WorkspaceApi>>().first()
        assertEquals(workspaceName1, workspace1.name)

        val newName = "new name! asdas"
        val nameChangeResponse = client.put("/api/workspace/name") {
            contentType(ContentType.Application.Json)
            setBody(
                WorkspaceNameChangeRequest(
                    workspace1.id,
                    newName
                )
            )
        }

        assertTrue { nameChangeResponse.status.isSuccess() }
        val getWorkspaceResponse2 = client.get("/api/workspace/user/email/$email") {
            contentType(ContentType.Application.Json)
        }

        val workspace2 = getWorkspaceResponse2.body<List<WorkspaceApi>>().first()
        assertEquals(newName, workspace2.name)
    }

    @Test
    fun `it should be possible to change the role of a user of a workspace`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val email1 = "rolechange1_${Random.nextInt(10000)}@test.com"
        val email2 = "rolechange2_${Random.nextInt(10000)}@test.com"
        val workspaceName1 = "workspace name"

        // Register first user (creates workspace with user as ADMIN)
        val response = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = workspaceName1,
                    name = "Name",
                    email = email1,
                    username = email1.substringBefore("@"),
                    password = "lasjbdalsdq08w9y&",
                )
            )
        }

        assertEquals(response.status, HttpStatusCode.Created)

        // Register second user
        val response2 = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = "other workspace",
                    name = "Name 2",
                    email = email2,
                    username = email2.substringBefore("@"),
                    password = "lasjbdalsdq08w9y&",
                )
            )
        }

        assertEquals(HttpStatusCode.Created, response2.status)

        val getWorkspaceResponse = client.get("/api/workspace/user/email/$email1") {
            contentType(ContentType.Application.Json)
        }

        val workspace1 = getWorkspaceResponse.body<List<WorkspaceApi>>().first()
        assertEquals(workspaceName1, workspace1.name)

        // Add second user to the workspace as ADMIN (so we have 2 admins)
        val addUserResponse = client.post("/api/workspace/user") {
            contentType(ContentType.Application.Json)
            setBody(
                AddUserToWorkspaceRequest(
                    username = email2.substringBefore("@"),
                    workspaceId = workspace1.id,
                    role = "ADMIN"
                )
            )
        }

        assertTrue(addUserResponse.status.isSuccess())

        val getUserInWorkspace = client.get(
            "/api/workspace/${workspace1.id}/user/${email1.substringBefore("@")}"
        ) {
            contentType(ContentType.Application.Json)
        }.body<WorkspaceUserApi>()

        // Now we can change the role since there's another admin
        val newRole = "EDITOR"
        val nameChangeResponse = client.put("/api/workspace/role") {
            contentType(ContentType.Application.Json)
            setBody(
                WorkspaceRoleChangeRequest(
                    workspaceId = workspace1.id,
                    userId = getUserInWorkspace.id,
                    newRole = newRole
                )
            )
        }

        assertTrue { nameChangeResponse.status.isSuccess() }
        val getUserInWorkspace2 = client.get(
            "/api/workspace/${workspace1.id}/user/${email1.substringBefore("@")}"
        ) {
            contentType(ContentType.Application.Json)
        }.body<WorkspaceUserApi>()

        assertEquals(newRole, getUserInWorkspace2.role)

        // Clean up
        db.deleteUserByEmail(email1)
        db.deleteUserByEmail(email2)
    }

    @Test
    fun `workspace should return document count`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val email = "doccount_${Random.nextInt(10000)}@test.com"
        val workspaceName = "workspace_doccount_test"

        // Register a user (which creates a workspace)
        val registerResponse = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = workspaceName,
                    name = "Test User",
                    email = email,
                    username = email.substringBefore("@"),
                    password = "testpassword123&",
                )
            )
        }

        assertEquals(HttpStatusCode.Created, registerResponse.status)

        // Get the workspace
        val getWorkspaceResponse = client.get("/api/workspace/user/email/$email") {
            contentType(ContentType.Application.Json)
        }

        assertEquals(HttpStatusCode.OK, getWorkspaceResponse.status)
        val workspaces = getWorkspaceResponse.body<List<WorkspaceApi>>()
        assertTrue(workspaces.isNotEmpty())

        val workspace = workspaces.first()

        val tutorialsCount = Tutorials.allTutorialsDocuments().count()

        // Registration seeds the workspace's tutorial documents, so it starts with those
        // instead of 0 - see AuthRouting.kt's register handler / TutorialsService.
        assertEquals(tutorialsCount, workspace.documentCount)

        // Create some documents in the workspace
        val document1 = DocumentApi(
            id = "doccount_test_1_${Random.nextInt()}",
            title = "Test Document 1",
            workspaceId = workspace.id,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L
        )

        val document2 = DocumentApi(
            id = "doccount_test_2_${Random.nextInt()}",
            title = "Test Document 2",
            workspaceId = workspace.id,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L
        )

        val document3 = DocumentApi(
            id = "doccount_test_3_${Random.nextInt()}",
            title = "Test Document 3",
            workspaceId = workspace.id,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L
        )

        val createDocsResponse = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(listOf(document1, document2, document3), workspace.id))
        }

        assertEquals(HttpStatusCode.OK, createDocsResponse.status)

        // Get the workspace again and verify document count
        val getWorkspaceResponse2 = client.get("/api/workspace/user/email/$email") {
            contentType(ContentType.Application.Json)
        }

        assertEquals(HttpStatusCode.OK, getWorkspaceResponse2.status)
        val workspaces2 = getWorkspaceResponse2.body<List<WorkspaceApi>>()
        val workspace2 = workspaces2.first()

        // Now workspace should have the tutorials plus the 3 new documents
        assertEquals(tutorialsCount + 3, workspace2.documentCount)

        // Clean up
        db.deleteDocumentById(document1.id)
        db.deleteDocumentById(document2.id)
        db.deleteDocumentById(document3.id)
        db.deleteUserByEmail(email)
    }

    @Test
    fun `it should NOT be possible to change the last admin to editor`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val email = "lastadmin_${Random.nextInt(10000)}@test.com"
        val workspaceName = "workspace_lastadmin_test"

        // Register a user (creates workspace with user as ADMIN)
        val response = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = workspaceName,
                    name = "Admin User",
                    email = email,
                    username = email.substringBefore("@"),
                    password = "testpassword123&",
                )
            )
        }

        assertEquals(HttpStatusCode.Created, response.status)

        // Get the workspace
        val getWorkspaceResponse = client.get("/api/workspace/user/email/$email") {
            contentType(ContentType.Application.Json)
        }

        val workspace = getWorkspaceResponse.body<List<WorkspaceApi>>().first()

        // Get user in workspace to get user ID
        val getUserInWorkspace = client.get(
            "/api/workspace/${workspace.id}/user/${email.substringBefore("@")}"
        ) {
            contentType(ContentType.Application.Json)
        }.body<WorkspaceUserApi>()

        // Verify user is ADMIN
        assertEquals("ADMIN", getUserInWorkspace.role)

        // Try to change the only admin to EDITOR - should fail
        val roleChangeResponse = client.put("/api/workspace/role") {
            contentType(ContentType.Application.Json)
            setBody(
                WorkspaceRoleChangeRequest(
                    workspaceId = workspace.id,
                    userId = getUserInWorkspace.id,
                    newRole = "EDITOR"
                )
            )
        }

        // Should return 409 Conflict
        assertEquals(HttpStatusCode.Conflict, roleChangeResponse.status)

        // Verify user is still ADMIN
        val getUserInWorkspace2 = client.get(
            "/api/workspace/${workspace.id}/user/${email.substringBefore("@")}"
        ) {
            contentType(ContentType.Application.Json)
        }.body<WorkspaceUserApi>()

        assertEquals("ADMIN", getUserInWorkspace2.role)

        // Clean up
        db.deleteUserByEmail(email)
    }

    @Test
    fun `it should be possible to change an admin to editor when there are multiple admins`() =
        testApplication {
            application {
                module(db, debugMode = true)
            }

            val client = defaultClient()
            val email1 = "multiadmin1_${Random.nextInt(10000)}@test.com"
            val email2 = "multiadmin2_${Random.nextInt(10000)}@test.com"
            val workspaceName = "workspace_multiadmin_test"

        // Register first user (creates workspace with user as ADMIN)
        val response1 = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = workspaceName,
                    name = "Admin User 1",
                    email = email1,
                    username = email1.substringBefore("@"),
                    password = "testpassword123&",
                )
            )
        }

            assertEquals(HttpStatusCode.Created, response1.status)

        // Register second user
        val response2 = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = "other workspace",
                    name = "Admin User 2",
                    email = email2,
                    username = email2.substringBefore("@"),
                    password = "testpassword123&",
                )
            )
        }

            assertEquals(HttpStatusCode.Created, response2.status)

            // Get the workspace of user 1
            val getWorkspaceResponse = client.get("/api/workspace/user/email/$email1") {
                contentType(ContentType.Application.Json)
            }

            val workspace = getWorkspaceResponse.body<List<WorkspaceApi>>().first()

            // Add second user to the workspace as ADMIN
            val addUserResponse = client.post("/api/workspace/user") {
                contentType(ContentType.Application.Json)
                setBody(
                    AddUserToWorkspaceRequest(
                        username = email2.substringBefore("@"),
                        workspaceId = workspace.id,
                        role = "ADMIN"
                    )
                )
            }

            assertTrue(addUserResponse.status.isSuccess())

            // Get first user in workspace to get user ID
            val getUser1InWorkspace = client.get(
                "/api/workspace/${workspace.id}/user/${email1.substringBefore("@")}"
            ) {
                contentType(ContentType.Application.Json)
            }.body<WorkspaceUserApi>()

            // Verify user1 is ADMIN
            assertEquals("ADMIN", getUser1InWorkspace.role)

            // Change first admin to EDITOR - should succeed because there's another admin
            val roleChangeResponse = client.put("/api/workspace/role") {
                contentType(ContentType.Application.Json)
                setBody(
                    WorkspaceRoleChangeRequest(
                        workspaceId = workspace.id,
                        userId = getUser1InWorkspace.id,
                        newRole = "EDITOR"
                    )
                )
            }

            // Should succeed
            assertTrue(roleChangeResponse.status.isSuccess())

            // Verify user1 is now EDITOR
            val getUser1InWorkspace2 = client.get(
                "/api/workspace/${workspace.id}/user/${email1.substringBefore("@")}"
            ) {
                contentType(ContentType.Application.Json)
            }.body<WorkspaceUserApi>()

            assertEquals("EDITOR", getUser1InWorkspace2.role)

            // Clean up
            db.deleteUserByEmail(email1)
            db.deleteUserByEmail(email2)
        }

    @Test
    fun `it should be possible to change an editor to admin`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val email1 = "editoradmin1_${Random.nextInt(10000)}@test.com"
        val email2 = "editoradmin2_${Random.nextInt(10000)}@test.com"
        val workspaceName = "workspace_editoradmin_test"

        // Register first user (creates workspace with user as ADMIN)
        val response1 = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = workspaceName,
                    name = "Admin User",
                    email = email1,
                    username = email1.substringBefore("@"),
                    password = "testpassword123&",
                )
            )
        }

        assertEquals(HttpStatusCode.Created, response1.status)

        // Register second user
        val response2 = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = "other workspace",
                    name = "Editor User",
                    email = email2,
                    username = email2.substringBefore("@"),
                    password = "testpassword123&",
                )
            )
        }

        assertEquals(HttpStatusCode.Created, response2.status)

        // Get the workspace of user 1
        val getWorkspaceResponse = client.get("/api/workspace/user/email/$email1") {
            contentType(ContentType.Application.Json)
        }

        val workspace = getWorkspaceResponse.body<List<WorkspaceApi>>().first()

        // Add second user to the workspace as EDITOR
        val addUserResponse = client.post("/api/workspace/user") {
            contentType(ContentType.Application.Json)
            setBody(
                AddUserToWorkspaceRequest(
                    username = email2.substringBefore("@"),
                    workspaceId = workspace.id,
                    role = "EDITOR"
                )
            )
        }

        assertTrue(addUserResponse.status.isSuccess())

        // Get second user in workspace to get user ID
        val getUser2InWorkspace = client.get(
            "/api/workspace/${workspace.id}/user/${email2.substringBefore("@")}"
        ) {
            contentType(ContentType.Application.Json)
        }.body<WorkspaceUserApi>()

        // Verify user2 is EDITOR
        assertEquals("EDITOR", getUser2InWorkspace.role)

        // Change editor to ADMIN - should succeed
        val roleChangeResponse = client.put("/api/workspace/role") {
            contentType(ContentType.Application.Json)
            setBody(
                WorkspaceRoleChangeRequest(
                    workspaceId = workspace.id,
                    userId = getUser2InWorkspace.id,
                    newRole = "ADMIN"
                )
            )
        }

        // Should succeed
        assertTrue(roleChangeResponse.status.isSuccess())

        // Verify user2 is now ADMIN
        val getUser2InWorkspace2 = client.get(
            "/api/workspace/${workspace.id}/user/${email2.substringBefore("@")}"
        ) {
            contentType(ContentType.Application.Json)
        }.body<WorkspaceUserApi>()

        assertEquals("ADMIN", getUser2InWorkspace2.role)

        // Clean up
        db.deleteUserByEmail(email1)
        db.deleteUserByEmail(email2)
    }

    @Test
    fun `changing the last admin to admin again should succeed`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val email = "sameadmin_${Random.nextInt(10000)}@test.com"
        val workspaceName = "workspace_sameadmin_test"

        // Register a user (creates workspace with user as ADMIN)
        val response = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = workspaceName,
                    name = "Admin User",
                    email = email,
                    username = email.substringBefore("@"),
                    password = "testpassword123&",
                )
            )
        }

        assertEquals(HttpStatusCode.Created, response.status)

        // Get the workspace
        val getWorkspaceResponse = client.get("/api/workspace/user/email/$email") {
            contentType(ContentType.Application.Json)
        }

        val workspace = getWorkspaceResponse.body<List<WorkspaceApi>>().first()

        // Get user in workspace to get user ID
        val getUserInWorkspace = client.get(
            "/api/workspace/${workspace.id}/user/${email.substringBefore("@")}"
        ) {
            contentType(ContentType.Application.Json)
        }.body<WorkspaceUserApi>()

        // Verify user is ADMIN
        assertEquals("ADMIN", getUserInWorkspace.role)

        // Change admin to ADMIN again - should succeed (no actual change)
        val roleChangeResponse = client.put("/api/workspace/role") {
            contentType(ContentType.Application.Json)
            setBody(
                WorkspaceRoleChangeRequest(
                    workspaceId = workspace.id,
                    userId = getUserInWorkspace.id,
                    newRole = "ADMIN"
                )
            )
        }

        // Should succeed
        assertTrue(roleChangeResponse.status.isSuccess())

        // Verify user is still ADMIN
        val getUserInWorkspace2 = client.get(
            "/api/workspace/${workspace.id}/user/${email.substringBefore("@")}"
        ) {
            contentType(ContentType.Application.Json)
        }.body<WorkspaceUserApi>()

        assertEquals("ADMIN", getUserInWorkspace2.role)

        // Clean up
        db.deleteUserByEmail(email)
    }

    @Test
    fun `it should search users by username and add them to workspace`() = testApplication {
        application {
            module(db, debugMode = true, adminKey = "somekey")
        }

        val client = defaultClient()

        val email1 = "search_owner_${Random.nextInt(100000)}@gmail.com"
        val username1 = "owner_${Random.nextInt(100000)}"
        val workspaceName = "search_test_workspace"

        // Register workspace owner
        val response1 = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = workspaceName,
                    name = "Owner User",
                    email = email1,
                    username = username1,
                    password = "testpassword123&",
                )
            )
        }
        assertEquals(HttpStatusCode.Created, response1.status)

        val uniqueSuffix = Random.nextInt(100000)
        val targetUsername = "target_member_$uniqueSuffix"
        val email2 = "target_member_$uniqueSuffix@gmail.com"

        // Register candidate user
        val response2 = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = "Target Workspace",
                    name = "Target Member",
                    email = email2,
                    username = targetUsername,
                    password = "testpassword123&",
                )
            )
        }
        assertEquals(HttpStatusCode.Created, response2.status)
        db.enableUserByEmail(email2)

        val workspace = client.get("/api/workspace/user/email/$email1") {
            contentType(ContentType.Application.Json)
        }.body<List<WorkspaceApi>>().first()

        // 1. Search candidate by username prefix/substring
        val searchResponse = client.get("/api/workspace/${workspace.id}/users/search?username=target_member") {
            contentType(ContentType.Application.Json)
        }
        assertEquals(HttpStatusCode.OK, searchResponse.status)
        val searchResults = searchResponse.body<PaginatedUserSearchResponse>()
        assertTrue(searchResults.users.any { it.username == targetUsername })

        // 2. Add candidate to workspace using username
        val addResponse = client.post("/api/workspace/user") {
            contentType(ContentType.Application.Json)
            setBody(
                AddUserToWorkspaceRequest(
                    username = targetUsername,
                    workspaceId = workspace.id,
                    role = "EDITOR"
                )
            )
        }
        assertTrue(addResponse.status.isSuccess())

        // 3. Candidate should now be in the workspace
        val userInWorkspace = client.get("/api/workspace/${workspace.id}/user/$targetUsername") {
            contentType(ContentType.Application.Json)
        }.body<WorkspaceUserApi>()
        assertEquals("EDITOR", userInWorkspace.role)

        // 4. Searching again should exclude candidate since they are already a member
        val searchAgainResponse = client.get("/api/workspace/${workspace.id}/users/search?username=target_member") {
            contentType(ContentType.Application.Json)
        }.body<PaginatedUserSearchResponse>()
        assertTrue(searchAgainResponse.users.none { it.username == targetUsername })

        // 5. Adding the candidate again should return 409 Conflict
        val addAgainResponse = client.post("/api/workspace/user") {
            contentType(ContentType.Application.Json)
            setBody(
                AddUserToWorkspaceRequest(
                    username = targetUsername,
                    workspaceId = workspace.id,
                    role = "EDITOR"
                )
            )
        }
        assertEquals(HttpStatusCode.Conflict, addAgainResponse.status)

        // Clean up
        db.deleteUserByEmail(email1)
        db.deleteUserByEmail(email2)
    }

    @Test
    fun `it should validate and clamp page and pageSize bounds in search and paginated endpoints`() = testApplication {
        application {
            module(db, debugMode = true, adminKey = "somekey")
        }

        val client = defaultClient()

        val email = "bounds_owner_${Random.nextInt(100000)}@gmail.com"
        val username = "bounds_${Random.nextInt(100000)}"
        val workspaceName = "bounds_test_workspace"

        val regResponse = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = workspaceName,
                    name = "Bounds User",
                    email = email,
                    username = username,
                    password = "testpassword123&",
                )
            )
        }
        assertEquals(HttpStatusCode.Created, regResponse.status)
        db.enableUserByEmail(email)

        val workspace = client.get("/api/workspace/user/email/$email") {
            contentType(ContentType.Application.Json)
        }.body<List<WorkspaceApi>>().first()

        // 1. Search with pageSize = 1000000 should be clamped to 100 and succeed (not 500 or unbounded)
        val searchHuge = client.get("/api/workspace/${workspace.id}/users/search?username=bounds&pageSize=1000000") {
            contentType(ContentType.Application.Json)
        }
        assertEquals(HttpStatusCode.OK, searchHuge.status)
        val searchHugeResult = searchHuge.body<PaginatedUserSearchResponse>()
        assertEquals(100, searchHugeResult.pageSize)

        // 2. Search with page = 0 and pageSize = 0 should be clamped to 1 and succeed (not PostgreSQL 500)
        val searchZero = client.get("/api/workspace/${workspace.id}/users/search?username=bounds&page=0&pageSize=0") {
            contentType(ContentType.Application.Json)
        }
        assertEquals(HttpStatusCode.OK, searchZero.status)
        val searchZeroResult = searchZero.body<PaginatedUserSearchResponse>()
        assertEquals(1, searchZeroResult.page)
        assertEquals(1, searchZeroResult.pageSize)

        // 3. Search with negative page and pageSize should be clamped to 1 and succeed
        val searchNegative = client.get("/api/workspace/${workspace.id}/users/search?username=bounds&page=-5&pageSize=-20") {
            contentType(ContentType.Application.Json)
        }
        assertEquals(HttpStatusCode.OK, searchNegative.status)
        val searchNegativeResult = searchNegative.body<PaginatedUserSearchResponse>()
        assertEquals(1, searchNegativeResult.page)
        assertEquals(1, searchNegativeResult.pageSize)

        // 4. Paginated users with page = -1 and pageSize = 1000000 should clamp to page 1 and pageSize 100
        val paginatedResponse = client.get("/api/workspace/${workspace.id}/users/paginated?page=-1&pageSize=1000000") {
            contentType(ContentType.Application.Json)
        }
        assertEquals(HttpStatusCode.OK, paginatedResponse.status)
        val paginatedResult = paginatedResponse.body<PaginatedWorkspaceUsersResponse>()
        assertEquals(1, paginatedResult.page)
        assertEquals(100, paginatedResult.pageSize)

        // 5. Search without page/pageSize answers the default page (1) and page size (5)
        val defaultSearch = client.get("/api/workspace/${workspace.id}/users/search?username=bounds") {
            contentType(ContentType.Application.Json)
        }
        assertEquals(HttpStatusCode.OK, defaultSearch.status)
        val defaultSearchResult = defaultSearch.body<PaginatedUserSearchResponse>()
        assertEquals(1, defaultSearchResult.page)
        assertEquals(5, defaultSearchResult.pageSize)

        // Clean up
        db.deleteUserByEmail(email)
    }

    @Test
    fun `it should paginate the user search when page and pageSize are given`() = testApplication {
        application {
            module(db, debugMode = true, adminKey = "somekey")
        }

        val client = defaultClient()

        val suffix = Random.nextInt(100000)
        val ownerEmail = "page_owner_$suffix@gmail.com"
        val ownerUsername = "page_owner_$suffix"

        val regResponse = client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = "Page Search Workspace",
                    name = "Page Owner",
                    email = ownerEmail,
                    username = ownerUsername,
                    password = "testpassword123&",
                )
            )
        }
        assertEquals(HttpStatusCode.Created, regResponse.status)
        db.enableUserByEmail(ownerEmail)

        val candidateEmails = mutableListOf<String>()
        repeat(2) { index ->
            val email = "page_cand_${suffix}_$index@gmail.com"
            val username = "page_cand_${suffix}_$index"
            val candidateResponse = client.post("/api/auth/register") {
                contentType(ContentType.Application.Json)
                setBody(
                    db.verifiedRegisterRequest(
                        workspaceName = "Candidate Workspace $index",
                        name = "Page Candidate $index",
                        email = email,
                        username = username,
                        password = "testpassword123&",
                    )
                )
            }
            assertEquals(HttpStatusCode.Created, candidateResponse.status)
            db.enableUserByEmail(email)
            candidateEmails.add(email)
        }

        val workspace = client.get("/api/workspace/user/email/$ownerEmail") {
            contentType(ContentType.Application.Json)
        }.body<List<WorkspaceApi>>().first()

        // Page 1 of 1-sized pages: one user and a next page.
        val firstPage = client.get(
            "/api/workspace/${workspace.id}/users/search?username=page_cand_${suffix}&page=1&pageSize=1"
        ) {
            contentType(ContentType.Application.Json)
        }.body<PaginatedUserSearchResponse>()
        assertEquals(1, firstPage.users.size)
        assertEquals(1, firstPage.page)
        assertEquals(1, firstPage.pageSize)
        assertTrue(firstPage.hasNextPage)

        // Page 2: the other user and no next page.
        val secondPage = client.get(
            "/api/workspace/${workspace.id}/users/search?username=page_cand_${suffix}&page=2&pageSize=1"
        ) {
            contentType(ContentType.Application.Json)
        }.body<PaginatedUserSearchResponse>()
        assertEquals(1, secondPage.users.size)
        assertEquals(2, secondPage.page)
        assertTrue(!secondPage.hasNextPage)
        assertTrue(firstPage.users.single().username != secondPage.users.single().username)

        // Without page/pageSize the default page (size 5) holds both candidates.
        val defaultSearch = client.get("/api/workspace/${workspace.id}/users/search?username=page_cand_${suffix}") {
            contentType(ContentType.Application.Json)
        }.body<PaginatedUserSearchResponse>()
        assertEquals(2, defaultSearch.users.size)
        assertEquals(1, defaultSearch.page)
        assertEquals(5, defaultSearch.pageSize)
        assertTrue(!defaultSearch.hasNextPage)

        // Clean up
        db.deleteUserByEmail(ownerEmail)
        candidateEmails.forEach { db.deleteUserByEmail(it) }
    }

    @Test
    fun `it should escape wildcards and exclude unconfirmed users`() = testApplication {
        application {
            module(db, debugMode = true, adminKey = "somekey")
        }

        val client = defaultClient()

        val suffix = Random.nextInt(100000)
        val ownerEmail = "sec_owner_$suffix@gmail.com"
        val ownerUsername = "sec_owner_$suffix"

        // Register owner
        client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = "Security Workspace",
                    name = "Sec Owner",
                    email = ownerEmail,
                    username = ownerUsername,
                    password = "testpassword123&",
                )
            )
        }
        db.enableUserByEmail(ownerEmail)

        val workspace = client.get("/api/workspace/user/email/$ownerEmail") {
            contentType(ContentType.Application.Json)
        }.body<List<WorkspaceApi>>().first()

        // Register active user with an underscore in username
        val activeEmail = "sec_active_$suffix@gmail.com"
        val activeUsername = "sec_user_$suffix"
        client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = "Other Workspace",
                    name = "Active User",
                    email = activeEmail,
                    username = activeUsername,
                    password = "testpassword123&",
                )
            )
        }
        db.enableUserByEmail(activeEmail)

        // Register active user WITHOUT an underscore (e.g. secxuser...)
        val activeEmail2 = "secxuser_$suffix@gmail.com"
        val activeUsername2 = "secxuser$suffix"
        client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = "Other Workspace 2",
                    name = "Active User 2",
                    email = activeEmail2,
                    username = activeUsername2,
                    password = "testpassword123&",
                )
            )
        }
        db.enableUserByEmail(activeEmail2)

        // Register unconfirmed user (disable after registration)
        val unconfirmedEmail = "sec_unconf_$suffix@gmail.com"
        val unconfirmedUsername = "sec_unconf_$suffix"
        client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = "Other Workspace 3",
                    name = "Unconfirmed User",
                    email = unconfirmedEmail,
                    username = unconfirmedUsername,
                    password = "testpassword123&",
                )
            )
        }
        db.disableUserByEmail(unconfirmedEmail)

        // 1. Literal underscore search: "sec_user_" should match sec_user_<suffix> but NOT secxuser<suffix>
        val underscoreSearch = client.get("/api/workspace/${workspace.id}/users/search?username=sec_user_") {
            contentType(ContentType.Application.Json)
        }
        assertEquals(HttpStatusCode.OK, underscoreSearch.status)
        val underscoreResults = underscoreSearch.body<PaginatedUserSearchResponse>()
        assertTrue(underscoreResults.users.any { it.username == activeUsername })
        assertTrue(underscoreResults.users.none { it.username == activeUsername2 })

        // 2. Unconfirmed user should NOT be returned
        val unconfirmedSearch = client.get("/api/workspace/${workspace.id}/users/search?username=sec_unconf") {
            contentType(ContentType.Application.Json)
        }
        assertEquals(HttpStatusCode.OK, unconfirmedSearch.status)
        val unconfirmedResults = unconfirmedSearch.body<PaginatedUserSearchResponse>()
        assertTrue(unconfirmedResults.users.none { it.username == unconfirmedUsername })

        // Clean up
        db.deleteUserByEmail(ownerEmail)
        db.deleteUserByEmail(activeEmail)
        db.deleteUserByEmail(activeEmail2)
        db.deleteUserByEmail(unconfirmedEmail)
    }

    @Test
    fun `autocomplete should search members in workspace and allow non-admin members`() = testApplication {
        application {
            module(db, debugMode = true, adminKey = "somekey")
        }

        val client = defaultClient()

        val ownerEmail = "ac_owner_${Random.nextInt(100000)}@gmail.com"
        val ownerUsername = "ac_owner_${Random.nextInt(100000)}"
        val memberEmail = "ac_member_${Random.nextInt(100000)}@gmail.com"
        val memberUsername = "ac_member_${Random.nextInt(100000)}"
        val outsiderEmail = "ac_outsider_${Random.nextInt(100000)}@gmail.com"
        val outsiderUsername = "ac_outsider_${Random.nextInt(100000)}"
        val workspaceName = "ac_test_workspace"

        // Register owner
        client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = workspaceName,
                    name = "Owner User",
                    email = ownerEmail,
                    username = ownerUsername,
                    password = "testpassword123&",
                )
            )
        }
        db.enableUserByEmail(ownerEmail)

        val workspace = client.get("/api/workspace/user/email/$ownerEmail") {
            contentType(ContentType.Application.Json)
        }.body<List<WorkspaceApi>>().first()

        // Register member
        client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = "another_ws",
                    name = "Member User",
                    email = memberEmail,
                    username = memberUsername,
                    password = "testpassword123&",
                )
            )
        }
        db.enableUserByEmail(memberEmail)

        // Register outsider (not added to workspace)
        client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = "outsider_ws",
                    name = "Outsider User",
                    email = outsiderEmail,
                    username = outsiderUsername,
                    password = "testpassword123&",
                )
            )
        }
        db.enableUserByEmail(outsiderEmail)

        // Add member to workspace as EDITOR
        val addMemberResponse = client.post("/api/workspace/user") {
            contentType(ContentType.Application.Json)
            setBody(
                AddUserToWorkspaceRequest(
                    username = memberUsername,
                    workspaceId = workspace.id,
                    role = "EDITOR"
                )
            )
        }
        assertTrue(addMemberResponse.status.isSuccess())

        // Autocomplete search should return member and owner, but NOT outsider
        val autocompleteResponse = client.get("/api/workspace/${workspace.id}/users/autocomplete?username=ac_") {
            contentType(ContentType.Application.Json)
        }
        assertEquals(HttpStatusCode.OK, autocompleteResponse.status)
        val autocompleteResult = autocompleteResponse.body<List<SearchUserApi>>()
        assertTrue(autocompleteResult.any { it.username == memberUsername })
        assertTrue(autocompleteResult.any { it.username == ownerUsername })
        assertTrue(autocompleteResult.none { it.username == outsiderUsername })

        // Clean up
        db.deleteUserByEmail(ownerEmail)
        db.deleteUserByEmail(memberEmail)
        db.deleteUserByEmail(outsiderEmail)
    }

    @Test
    fun `autocomplete should rank the exact username match before prefixed matches`() = testApplication {
        application {
            module(db, debugMode = true, adminKey = "somekey")
        }

        val client = defaultClient()

        val suffix = Random.nextInt(100000)
        val ownerEmail = "rank_owner_$suffix@gmail.com"
        val ownerUsername = "rank_owner_$suffix"
        val exactUsername = "rank_alex_$suffix"

        client.post("/api/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(
                db.verifiedRegisterRequest(
                    workspaceName = "Rank Exact Workspace",
                    name = "Rank Owner",
                    email = ownerEmail,
                    username = ownerUsername,
                    password = "testpassword123&",
                )
            )
        }
        db.enableUserByEmail(ownerEmail)

        val workspace = client.get("/api/workspace/user/email/$ownerEmail") {
            contentType(ContentType.Application.Json)
        }.body<List<WorkspaceApi>>().first()

        // The exact match plus five names that sort before it alphabetically: six members matching
        // the query, but only five fit in the autocomplete limit.
        val usernames = listOf(exactUsername) + ('a'..'e').map { "$it$exactUsername" }
        usernames.forEachIndexed { index, username ->
            val email = "$username@gmail.com"
            client.post("/api/auth/register") {
                contentType(ContentType.Application.Json)
                setBody(
                    db.verifiedRegisterRequest(
                        workspaceName = "Rank Candidate Workspace $index",
                        name = "Rank Candidate $index",
                        email = email,
                        username = username,
                        password = "testpassword123&",
                    )
                )
            }
            db.enableUserByEmail(email)

            val addResponse = client.post("/api/workspace/user") {
                contentType(ContentType.Application.Json)
                setBody(
                    AddUserToWorkspaceRequest(
                        username = username,
                        workspaceId = workspace.id,
                        role = "EDITOR"
                    )
                )
            }
            assertTrue(addResponse.status.isSuccess())
        }

        val response = client.get("/api/workspace/${workspace.id}/users/autocomplete?username=$exactUsername") {
            contentType(ContentType.Application.Json)
        }
        assertEquals(HttpStatusCode.OK, response.status)
        val results = response.body<List<SearchUserApi>>()
        assertEquals(5, results.size)
        // Without the exact-match ranking the five prefixed names would fill the limit and the
        // exact match would be missing.
        assertEquals(exactUsername, results.first().username)

        // Clean up
        db.deleteUserByEmail(ownerEmail)
        usernames.forEach { db.deleteUserByEmail("$it@gmail.com") }
    }
}
