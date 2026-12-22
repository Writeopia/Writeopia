@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.gateway

import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.headers
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import io.writeopia.api.core.auth.repository.deleteUserByEmail
import io.writeopia.api.documents.documents.repository.deleteDocumentById
import io.writeopia.api.geteway.module
import io.writeopia.databse.configurePersistence
import io.writeopia.sdk.models.api.request.documents.FolderDiffRequest
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.serialization.data.DocumentApi
import io.writeopia.sdk.serialization.data.FolderApi
import io.writeopia.sdk.serialization.data.StoryStepApi
import io.writeopia.sdk.serialization.extensions.toApi
import io.writeopia.sdk.serialization.json.SendDocumentsRequest
import io.writeopia.sdk.serialization.json.SendFoldersRequest
import io.writeopia.sdk.serialization.request.CloneDocumentsRequest
import io.writeopia.sdk.serialization.request.CreateFolderRequest
import io.writeopia.sdk.serialization.request.DeleteDocumentsRequest
import io.writeopia.sdk.serialization.request.FavoriteDocumentRequest
import io.writeopia.sdk.serialization.request.MoveFolderRequest
import io.writeopia.sdk.serialization.request.UpsertDocumentRequest
import io.writeopia.sdk.serialization.request.WorkspaceDiffRequest
import io.writeopia.sdk.serialization.response.FolderContentResponse
import io.writeopia.sdk.serialization.response.SearchResponse
import io.writeopia.sdk.serialization.response.WorkspaceDiffResponse
import io.writeopia.sdk.utils.iterables.Rank
import junit.framework.TestCase.assertFalse
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

class DocumentationIntegrationTests {

    private val db = configurePersistence()

    @Test
    fun `it should be possible to save and query document by id`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspace = Random.nextInt().toString()

        val documentApiList = listOf(
            DocumentApi(
                id = "testiaskkakakaka_${Random.nextInt()}",
                title = "Test Note",
                workspaceId = workspace,
                parentId = "parentIdddd",
                isLocked = false,
                createdAt = 1000L,
                lastUpdatedAt = 2000L,
                lastSyncedAt = 0L
            )
        )

        val response = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(documentApiList, workspace))
        }

        assertEquals(HttpStatusCode.OK, response.status)

        val response1 =
            client.get("/api/docs/workspace/$workspace/document/${documentApiList.first().id}")
        assertEquals(HttpStatusCode.OK, response1.status)

        val actual = response1.body<DocumentApi>().copy(lastSyncedAt = 0L)

        assertEquals(
            documentApiList.first(),
            actual
        )

        documentApiList.forEach { documentApi ->
            db.deleteDocumentById(documentApi.id)
        }
    }

    @Test
    fun `it should be possible to change the name of a workspace`() = testApplication {

    }

    @Test
    fun `it should be possible to save and query folder by id`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()

        val folderApiList = listOf(
            FolderApi(
                id = "testiaskkakakaka_${Random.nextInt()}",
                title = "Test Note",
                parentId = "parentIdddd",
                createdAt = Clock.System.now(),
                lastUpdatedAt = Clock.System.now(),
                workspaceId = "",
                itemCount = 0L,
            )
        )

        val response = client.post("/api/docs/workspace/folder") {
            contentType(ContentType.Application.Json)
            setBody(SendFoldersRequest(folderApiList, "someSpace"))
        }

        assertEquals(HttpStatusCode.OK, response.status)

        val response1 =
            client.get("/api/docs/workspace/someSpace/folder/${folderApiList.first().id}")
        val actual = response1.body<FolderApi>()

        assertEquals(HttpStatusCode.OK, response1.status)
        assertEquals(folderApiList.first().id, actual.id)

        folderApiList.forEach { documentApi ->
            db.deleteDocumentById(documentApi.id)
        }
    }

    @Test
    fun `it should be possible to save and query documents by parent id`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()

        val workspace = Random.nextInt().toString()

        val documentApiList = listOf(
            DocumentApi(
                id = "testiaskkakakaka_${Random.nextInt()}",
                title = "Test Note",
                workspaceId = workspace,
                parentId = "parentIdddd",
                isLocked = false,
                createdAt = 1000L,
                lastUpdatedAt = 2000L,
                lastSyncedAt = 2000
            )
        )

        val response = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(documentApiList, workspace))
        }

        assertEquals(HttpStatusCode.OK, response.status)

        val response1 = client.get(
            "/api/docs/workspace/$workspace/document/parent/${documentApiList.first().parentId}"
        )

        assertEquals(HttpStatusCode.OK, response1.status)
        assertEquals(listOf(documentApiList.first()), response1.body())

        documentApiList.forEach { documentApi ->
            db.deleteDocumentById(documentApi.id)
        }
    }

    @Test
    fun `it should be possible to save and query ids by parent id`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()

        val workspace = Random.nextInt().toString()
        val documentApi = DocumentApi(
            id = "testias_${Random.nextInt()}",
            title = "Test Note",
            workspaceId = workspace,
            parentId = "parentId",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L
        )

        val response = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(listOf(documentApi), workspace))
        }

        assertEquals(HttpStatusCode.OK, response.status)

        val response1 =
            client.get("/api/docs/workspace/$workspace/document/parent/${documentApi.parentId}")

        assertEquals(HttpStatusCode.OK, response1.status)
        assertEquals(
            listOf(documentApi).map { it.id },
            response1.body<List<DocumentApi>>().map { it.id }
        )

        db.deleteDocumentById(documentApi.id)
    }

    @Test
    fun `it should be possible to get diff of folders with documents`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspace = Random.nextInt().toString()

        val content: Map<String, StoryStepApi> = mapOf(
            Rank.at(0) to StoryStep(type = StoryTypes.TEXT.type, text = "message1"),
            Rank.at(1) to StoryStep(type = StoryTypes.TEXT.type, text = "message2"),
            Rank.at(2) to StoryStep(type = StoryTypes.TEXT.type, text = "message3"),
            Rank.at(3) to StoryStep(type = StoryTypes.TEXT.type, text = "message4"),
        ).mapValues { (position, step) ->
            step.toApi(position)
        }

        val documentApi = DocumentApi(
            id = "testias_${Random.nextInt()}",
            title = "Test Note",
            workspaceId = workspace,
            parentId = "parentId",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 4000,
            content = content.values.toList()
        )

        val documentApi2 = documentApi.copy(id = "testias2_${Random.nextInt()}", lastUpdatedAt = 4000L)

        val response = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(listOf(documentApi), workspace))
        }

        assertEquals(HttpStatusCode.OK, response.status)

        val response1 = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(listOf(documentApi2), workspace))
        }

        assertEquals(HttpStatusCode.OK, response1.status)

        val request = FolderDiffRequest(
            folderId = "parentId",
            workspaceId = workspace,
            lastFolderSync = 3000L
        )

        val response2 = client.post("/api/docs/workspace/document/folder/diff") {
            contentType(ContentType.Application.Json)
            setBody(request)
        }

        assertEquals(HttpStatusCode.OK, response2.status)

        val diff = response2.body<FolderContentResponse>()

        assertEquals(listOf(documentApi2), diff.documents)
        assertEquals(emptyList<FolderApi>(), diff.folders)

        db.deleteDocumentById(documentApi.id)
        db.deleteDocumentById(documentApi2.id)
    }

    @Test
    fun `folder diff should return subfolders along with documents`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()
        val parentFolderId = "parentFolder_${Random.nextInt()}"

        // Create subfolders inside the parent folder
        val subfolder1 = FolderApi(
            id = "subfolder1_${Random.nextInt()}",
            title = "Subfolder 1",
            parentId = parentFolderId,
            createdAt = Clock.System.now(),
            lastUpdatedAt = Clock.System.now(),
            workspaceId = workspaceId,
            itemCount = 0L,
        )

        val subfolder2 = FolderApi(
            id = "subfolder2_${Random.nextInt()}",
            title = "Subfolder 2",
            parentId = parentFolderId,
            createdAt = Clock.System.now(),
            lastUpdatedAt = Clock.System.now(),
            workspaceId = workspaceId,
            itemCount = 0L,
        )

        // Create a folder that is NOT a child of parentFolder (should not be returned)
        val unrelatedFolder = FolderApi(
            id = "unrelatedFolder_${Random.nextInt()}",
            title = "Unrelated Folder",
            parentId = "someOtherParent",
            createdAt = Clock.System.now(),
            lastUpdatedAt = Clock.System.now(),
            workspaceId = workspaceId,
            itemCount = 0L,
        )

        // Create a document inside the parent folder
        val document = DocumentApi(
            id = "doc_${Random.nextInt()}",
            title = "Document in Parent",
            workspaceId = workspaceId,
            parentId = parentFolderId,
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L
        )

        // Save folders
        val folderResponse = client.post("/api/docs/workspace/folder") {
            contentType(ContentType.Application.Json)
            setBody(
                SendFoldersRequest(
                    listOf(subfolder1, subfolder2, unrelatedFolder),
                    workspaceId
                )
            )
        }
        assertEquals(HttpStatusCode.OK, folderResponse.status)

        // Save document
        val documentResponse = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(listOf(document), workspaceId))
        }
        assertEquals(HttpStatusCode.OK, documentResponse.status)

        // Request folder diff
        val request = FolderDiffRequest(
            folderId = parentFolderId,
            workspaceId = workspaceId,
            lastFolderSync = 0L
        )

        val diffResponse = client.post("/api/docs/workspace/document/folder/diff") {
            contentType(ContentType.Application.Json)
            setBody(request)
        }

        assertEquals(HttpStatusCode.OK, diffResponse.status)

        val diff = diffResponse.body<FolderContentResponse>()

        // Verify subfolders are returned
        assertEquals(2, diff.folders.size)
        assertTrue(diff.folders.any { it.id == subfolder1.id })
        assertTrue(diff.folders.any { it.id == subfolder2.id })
        // Verify unrelated folder is NOT returned
        assertFalse(diff.folders.any { it.id == unrelatedFolder.id })

        // Verify document is returned
        assertEquals(1, diff.documents.size)
        assertEquals(document.id, diff.documents.first().id)

        // Clean up
        db.deleteDocumentById(document.id)
    }

    @Test
    fun `folder diff should return empty lists when folder has no children`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()
        val emptyFolderId = "emptyFolder_${Random.nextInt()}"

        // Request folder diff for a folder with no children
        val request = FolderDiffRequest(
            folderId = emptyFolderId,
            workspaceId = workspaceId,
            lastFolderSync = 0L
        )

        val diffResponse = client.post("/api/docs/workspace/document/folder/diff") {
            contentType(ContentType.Application.Json)
            setBody(request)
        }

        assertEquals(HttpStatusCode.OK, diffResponse.status)

        val diff = diffResponse.body<FolderContentResponse>()

        // Verify empty lists are returned
        assertEquals(0, diff.folders.size)
        assertEquals(0, diff.documents.size)
    }

    @Test
    fun `it should be possible to get diff of workspace`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()

        val workspaceId = Random.nextInt().toString()

        val documentApi = DocumentApi(
            id = "testias_${Random.nextInt()}",
            title = "Test Note",
            workspaceId = workspaceId,
            parentId = "parentId",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 4000
        )

        val documentApi2 = documentApi.copy(id = "testias2_${Random.nextInt()}", lastUpdatedAt = 4000L)

        val response = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(listOf(documentApi), workspaceId))
        }

        assertEquals(HttpStatusCode.OK, response.status)

        val response1 = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(listOf(documentApi2), workspaceId))
        }

        assertEquals(HttpStatusCode.OK, response1.status)

        val request = WorkspaceDiffRequest(
            workspaceId = workspaceId,
            lastSync = 0
        )

        val response2 = client.post("/api/docs/workspace/diff") {
            contentType(ContentType.Application.Json)
            setBody(request)
        }

        assertEquals(HttpStatusCode.OK, response2.status)
        assertEquals(
            listOf(documentApi, documentApi2).map { it.id },
            response2.body<WorkspaceDiffResponse>().documents.map { it.id }
        )

        db.deleteDocumentById(documentApi.id)
        db.deleteDocumentById(documentApi2.id)
    }

    @Test
    fun `the workspace diff should not return deleted documents`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()

        val workspaceId = Random.nextInt().toString()

        val kept = DocumentApi(
            id = "workspace_diff_kept",
            title = "Kept",
            workspaceId = workspaceId,
            parentId = "parentId",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 4000
        )
        val deleted = kept.copy(id = "workspace_diff_deleted", title = "Deleted")

        val sendResponse = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(listOf(kept, deleted), workspaceId))
        }
        assertEquals(HttpStatusCode.OK, sendResponse.status)

        // Soft deleted, as the delete route does.
        db.deleteDocumentById(deleted.id)

        val diffResponse = client.post("/api/docs/workspace/diff") {
            contentType(ContentType.Application.Json)
            setBody(WorkspaceDiffRequest(workspaceId = workspaceId, lastSync = 0))
        }

        assertEquals(HttpStatusCode.OK, diffResponse.status)
        assertEquals(
            listOf(kept.id),
            diffResponse.body<WorkspaceDiffResponse>().documents.map { it.id }
        )

        db.deleteDocumentById(kept.id)
    }

    @Test
    fun `it should be possible to get folder contents with folders and documents`() =
        testApplication {
            application {
                module(db, debugMode = true)
            }

            val client = defaultClient()
            val workspaceId = Random.nextInt().toString()
            val parentFolderId = "parentFolderId_${Random.nextInt()}"

            val childFolder1 = FolderApi(
                id = "childFolder1_${Random.nextInt()}",
                title = "Child Folder 1",
                parentId = parentFolderId,
                createdAt = Clock.System.now(),
                lastUpdatedAt = Clock.System.now(),
                workspaceId = workspaceId,
                itemCount = 0L,
            )

            val childFolder2 = FolderApi(
                id = "childFolder2_${Random.nextInt()}",
                title = "Child Folder 2",
                parentId = parentFolderId,
                createdAt = Clock.System.now(),
                lastUpdatedAt = Clock.System.now(),
                workspaceId = workspaceId,
                itemCount = 0L,
            )

            val document1 = DocumentApi(
                id = "document1_${Random.nextInt()}",
                title = "Document 1",
                workspaceId = workspaceId,
                parentId = parentFolderId,
                isLocked = false,
                createdAt = 1000L,
                lastUpdatedAt = 2000L,
                lastSyncedAt = 0L
            )

            val document2 = DocumentApi(
                id = "document2_${Random.nextInt()}",
                title = "Document 2",
                workspaceId = workspaceId,
                parentId = parentFolderId,
                isLocked = false,
                createdAt = 1000L,
                lastUpdatedAt = 2000L,
                lastSyncedAt = 0L
            )

            // Save folders
            val folderResponse = client.post("/api/docs/workspace/folder") {
                contentType(ContentType.Application.Json)
                setBody(SendFoldersRequest(listOf(childFolder1, childFolder2), workspaceId))
            }

            assertEquals(HttpStatusCode.OK, folderResponse.status)

            // Save documents
            val documentResponse = client.post("/api/docs/workspace/document") {
                contentType(ContentType.Application.Json)
                setBody(SendDocumentsRequest(listOf(document1, document2), workspaceId))
            }

            assertEquals(HttpStatusCode.OK, documentResponse.status)

            // Get folder contents
            val contentsResponse =
                client.get("/api/docs/workspace/$workspaceId/folder/$parentFolderId/contents")

            assertEquals(HttpStatusCode.OK, contentsResponse.status)

            val contents = contentsResponse.body<FolderContentResponse>()

            // Verify folders
            assertEquals(2, contents.folders.size)
            assertEquals(
                listOf(childFolder1.id, childFolder2.id).sorted(),
                contents.folders.map { it.id }.sorted()
            )

            // Verify documents
            assertEquals(2, contents.documents.size)
            assertEquals(
                listOf(document1.id, document2.id).sorted(),
                contents.documents.map { it.id }.sorted()
            )

            // Clean up
            db.deleteDocumentById(document1.id)
            db.deleteDocumentById(document2.id)
        }

    @Test
    fun `the path of a folder goes from the root down to it`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()
        val now = Clock.System.now()

        fun folder(id: String, parentId: String) = FolderApi(
            id = "$id-$workspaceId",
            title = "Folder $id",
            parentId = parentId,
            createdAt = now,
            lastUpdatedAt = now,
            workspaceId = workspaceId,
            itemCount = 0L,
        )

        val a = folder("a", "root")
        val b = folder("b", a.id)
        val c = folder("c", b.id)
        val other = folder("other", "root")

        val saveResponse = client.post("/api/docs/workspace/folder") {
            contentType(ContentType.Application.Json)
            setBody(SendFoldersRequest(listOf(a, b, c, other), workspaceId))
        }
        assertEquals(HttpStatusCode.OK, saveResponse.status)

        val pathResponse = client.get("/api/docs/workspace/$workspaceId/folder/${c.id}/path")
        assertEquals(HttpStatusCode.OK, pathResponse.status)
        assertEquals(listOf(a.id, b.id, c.id), pathResponse.body<List<FolderApi>>().map { it.id })

        val topLevelResponse = client.get("/api/docs/workspace/$workspaceId/folder/${a.id}/path")
        assertEquals(listOf(a.id), topLevelResponse.body<List<FolderApi>>().map { it.id })

        val missingResponse = client.get("/api/docs/workspace/$workspaceId/folder/missing/path")
        assertEquals(HttpStatusCode.NotFound, missingResponse.status)

        // Clean up
        db.deleteDocumentById(a.id, b.id, c.id, other.id)
    }

    @Test
    fun `it should be possible to create a folder inside another folder`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()
        val parentFolderId = "parentFolderId"

        // First, create a parent folder
        val parentFolder = FolderApi(
            id = parentFolderId,
            title = "Parent Folder",
            parentId = "root",
            createdAt = Clock.System.now(),
            lastUpdatedAt = Clock.System.now(),
            workspaceId = workspaceId,
            itemCount = 0L,
        )

        val parentFolderResponse = client.post("/api/docs/workspace/folder") {
            contentType(ContentType.Application.Json)
            setBody(SendFoldersRequest(listOf(parentFolder), workspaceId))
        }

        assertEquals(HttpStatusCode.OK, parentFolderResponse.status)

        // Create a child folder inside the parent folder
        val createFolderRequest = CreateFolderRequest(title = "Child Folder")

        val createResponse =
            client.post("/api/docs/workspace/$workspaceId/folder/$parentFolderId/create") {
                contentType(ContentType.Application.Json)
                setBody(createFolderRequest)
            }

        assertEquals(HttpStatusCode.Created, createResponse.status)

        val createdFolder = createResponse.body<FolderApi>()

        // Verify the folder was created with correct properties
        assertEquals(createFolderRequest.title, createdFolder.title)
        assertEquals(parentFolderId, createdFolder.parentId)
        assertEquals(workspaceId, createdFolder.workspaceId)
        assertEquals(0L, createdFolder.itemCount)
        assertEquals(false, createdFolder.favorite)
        // Verify ID was generated (not empty)
        assertTrue(createdFolder.id.isNotEmpty())
        assertTrue(createdFolder.id != parentFolderId)

        // Verify the folder appears in the parent folder's contents
        val contentsResponse =
            client.get("/api/docs/workspace/$workspaceId/folder/$parentFolderId/contents")
        assertEquals(HttpStatusCode.OK, contentsResponse.status)

        val contents = contentsResponse.body<FolderContentResponse>()
        assertTrue(contents.folders.any { it.id == createdFolder.id })
        assertEquals(
            createFolderRequest.title,
            contents.folders.first { it.id == createdFolder.id }.title
        )

        // Clean up
        db.deleteDocumentById(createdFolder.id)
    }

    @Test
    fun `it should be possible to upsert a new document`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()

        val documentApi = DocumentApi(
            id = "upsertTestDocument",
            title = "New Document",
            workspaceId = workspaceId,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L
        )

        val upsertRequest = UpsertDocumentRequest(document = documentApi)

        val response = client.post("/api/docs/workspace/$workspaceId/document/upsert") {
            contentType(ContentType.Application.Json)
            setBody(upsertRequest)
        }

        assertEquals(HttpStatusCode.OK, response.status)

        val upsertedDocument = response.body<DocumentApi>()

        // Verify the document was created
        assertEquals(documentApi.id, upsertedDocument.id)
        assertEquals(documentApi.title, upsertedDocument.title)
        assertEquals(workspaceId, upsertedDocument.workspaceId)
        assertEquals(documentApi.parentId, upsertedDocument.parentId)

        // Verify the document can be retrieved
        val getResponse = client.get("/api/docs/workspace/$workspaceId/document/${documentApi.id}")
        assertEquals(HttpStatusCode.OK, getResponse.status)
        val retrievedDocument = getResponse.body<DocumentApi>()
        assertEquals(documentApi.id, retrievedDocument.id)
        assertEquals(documentApi.title, retrievedDocument.title)

        // Clean up
        db.deleteDocumentById(documentApi.id)
    }

    @Test
    fun `it should be possible to upsert an existing document to update it`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()

        // First, create a document
        val originalDocument = DocumentApi(
            id = "upsertUpdateTestDocument",
            title = "Original Title",
            workspaceId = workspaceId,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L
        )

        val createResponse = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(listOf(originalDocument), workspaceId))
        }

        assertEquals(HttpStatusCode.OK, createResponse.status)

        // Now update the document via upsert
        val updatedDocument = originalDocument.copy(
            title = "Updated Title",
            lastUpdatedAt = 3000L
        )

        val upsertRequest = UpsertDocumentRequest(document = updatedDocument)

        val upsertResponse = client.post("/api/docs/workspace/$workspaceId/document/upsert") {
            contentType(ContentType.Application.Json)
            setBody(upsertRequest)
        }

        assertEquals(HttpStatusCode.OK, upsertResponse.status)

        val upsertedDocument = upsertResponse.body<DocumentApi>()

        // Verify the document was updated
        assertEquals(originalDocument.id, upsertedDocument.id)
        assertEquals("Updated Title", upsertedDocument.title)
        assertEquals(workspaceId, upsertedDocument.workspaceId)

        // Verify the updated document can be retrieved
        val getResponse =
            client.get("/api/docs/workspace/$workspaceId/document/${originalDocument.id}")
        assertEquals(HttpStatusCode.OK, getResponse.status)
        val retrievedDocument = getResponse.body<DocumentApi>()
        assertEquals(originalDocument.id, retrievedDocument.id)
        assertEquals("Updated Title", retrievedDocument.title)

        // Clean up
        db.deleteDocumentById(originalDocument.id)
    }

    @Test
    fun `it should be possible to delete a folder`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()

        // First, create a folder
        val folder = FolderApi(
            id = "folderToDelete_${Random.nextInt()}",
            title = "Folder To Delete",
            parentId = "root",
            createdAt = Clock.System.now(),
            lastUpdatedAt = Clock.System.now(),
            workspaceId = workspaceId,
            itemCount = 0L,
        )

        val createResponse = client.post("/api/docs/workspace/folder") {
            contentType(ContentType.Application.Json)
            setBody(SendFoldersRequest(listOf(folder), workspaceId))
        }

        assertEquals(HttpStatusCode.OK, createResponse.status)

        // Verify folder exists
        val getResponse = client.get("/api/docs/workspace/$workspaceId/folder/${folder.id}")
        assertEquals(HttpStatusCode.OK, getResponse.status)

        // Delete the folder
        val deleteResponse = client.delete("/api/docs/workspace/$workspaceId/folder/${folder.id}")

        assertEquals(HttpStatusCode.OK, deleteResponse.status)

        // Verify folder is deleted
        val getAfterDeleteResponse =
            client.get("/api/docs/workspace/$workspaceId/folder/${folder.id}")
        assertEquals(HttpStatusCode.NotFound, getAfterDeleteResponse.status)
    }

    @Test
    fun `a deleted folder cannot be recreated by a client re-sending it`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()

        val folder = FolderApi(
            id = "tombstoned_${Random.nextInt()}",
            title = "Deleted elsewhere",
            parentId = "root",
            createdAt = Clock.System.now(),
            lastUpdatedAt = Clock.System.now(),
            workspaceId = workspaceId,
            itemCount = 0L,
        )

        val createResponse = client.post("/api/docs/workspace/folder") {
            contentType(ContentType.Application.Json)
            setBody(SendFoldersRequest(listOf(folder), workspaceId))
        }
        assertEquals(HttpStatusCode.OK, createResponse.status)

        val deleteResponse = client.delete("/api/docs/workspace/$workspaceId/folder/${folder.id}")
        assertEquals(HttpStatusCode.OK, deleteResponse.status)

        // A device that still holds the folder re-sends it, as a stale copy with a newer timestamp.
        val resendResponse = client.post("/api/docs/workspace/folder") {
            contentType(ContentType.Application.Json)
            setBody(SendFoldersRequest(listOf(folder.copy(lastUpdatedAt = Clock.System.now())), workspaceId))
        }
        assertEquals(HttpStatusCode.OK, resendResponse.status)

        // The tombstone wins: the folder stays deleted everywhere it could show up.
        val getResponse = client.get("/api/docs/workspace/$workspaceId/folder/${folder.id}")
        assertEquals(HttpStatusCode.NotFound, getResponse.status)

        val rootContents = client.get("/api/docs/workspace/$workspaceId/folder/root/contents")
            .body<FolderContentResponse>()
        assertFalse(rootContents.folders.any { it.id == folder.id })

        val workspaceDiff = client.post("/api/docs/workspace/diff") {
            contentType(ContentType.Application.Json)
            setBody(WorkspaceDiffRequest(workspaceId, 0L))
        }.body<WorkspaceDiffResponse>()
        assertFalse(workspaceDiff.folders.any { it.id == folder.id })

        // Deleting it again is a no-op 404, not a crash.
        val secondDelete = client.delete("/api/docs/workspace/$workspaceId/folder/${folder.id}")
        assertEquals(HttpStatusCode.NotFound, secondDelete.status)
    }

    @Test
    fun `a folder cannot be created inside a deleted folder`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()

        val parent = FolderApi(
            id = "deletedParent_${Random.nextInt()}",
            title = "Deleted parent",
            parentId = "root",
            createdAt = Clock.System.now(),
            lastUpdatedAt = Clock.System.now(),
            workspaceId = workspaceId,
            itemCount = 0L,
        )

        val createResponse = client.post("/api/docs/workspace/folder") {
            contentType(ContentType.Application.Json)
            setBody(SendFoldersRequest(listOf(parent), workspaceId))
        }
        assertEquals(HttpStatusCode.OK, createResponse.status)

        val deleteResponse = client.delete("/api/docs/workspace/$workspaceId/folder/${parent.id}")
        assertEquals(HttpStatusCode.OK, deleteResponse.status)

        // A device that created a child offline, before learning the parent was deleted, sends it.
        val orphan = parent.copy(id = "orphan_${Random.nextInt()}", title = "Made offline", parentId = parent.id)
        val sendOrphan = client.post("/api/docs/workspace/folder") {
            contentType(ContentType.Application.Json)
            setBody(SendFoldersRequest(listOf(orphan), workspaceId))
        }
        assertEquals(HttpStatusCode.OK, sendOrphan.status)

        val getOrphan = client.get("/api/docs/workspace/$workspaceId/folder/${orphan.id}")
        assertEquals(HttpStatusCode.NotFound, getOrphan.status)

        // A sibling under a live parent is still accepted as usual.
        val sibling = parent.copy(id = "sibling_${Random.nextInt()}", title = "Under root")
        client.post("/api/docs/workspace/folder") {
            contentType(ContentType.Application.Json)
            setBody(SendFoldersRequest(listOf(sibling), workspaceId))
        }
        val getSibling = client.get("/api/docs/workspace/$workspaceId/folder/${sibling.id}")
        assertEquals(HttpStatusCode.OK, getSibling.status)
    }

    @Test
    fun `it should recursively delete nested folders and documents when deleting a parent folder`() =
        testApplication {
            application {
                module(db, debugMode = true)
            }

            val client = defaultClient()
            val workspaceId = Random.nextInt().toString()

            // Create folder structure:
            // parentFolder
            // ├── childFolder1
            // │   ├── grandchildFolder
            // │   │   └── deepDocument
            // │   └── childDocument1
            // ├── childFolder2
            // │   └── childDocument2
            // └── parentDocument

            val parentFolder = FolderApi(
                id = "parentFolder_${Random.nextInt()}",
                title = "Parent Folder",
                parentId = "root",
                createdAt = Clock.System.now(),
                lastUpdatedAt = Clock.System.now(),
                workspaceId = workspaceId,
                itemCount = 0L,
            )

            val childFolder1 = FolderApi(
                id = "childFolder1_${Random.nextInt()}",
                title = "Child Folder 1",
                parentId = parentFolder.id,
                createdAt = Clock.System.now(),
                lastUpdatedAt = Clock.System.now(),
                workspaceId = workspaceId,
                itemCount = 0L,
            )

            val childFolder2 = FolderApi(
                id = "childFolder2_${Random.nextInt()}",
                title = "Child Folder 2",
                parentId = parentFolder.id,
                createdAt = Clock.System.now(),
                lastUpdatedAt = Clock.System.now(),
                workspaceId = workspaceId,
                itemCount = 0L,
            )

            val grandchildFolder = FolderApi(
                id = "grandchildFolder_${Random.nextInt()}",
                title = "Grandchild Folder",
                parentId = childFolder1.id,
                createdAt = Clock.System.now(),
                lastUpdatedAt = Clock.System.now(),
                workspaceId = workspaceId,
                itemCount = 0L,
            )

            val parentDocument = DocumentApi(
                id = "parentDoc_${Random.nextInt()}",
                title = "Parent Document",
                workspaceId = workspaceId,
                parentId = parentFolder.id,
                isLocked = false,
                createdAt = 1000L,
                lastUpdatedAt = 2000L,
                lastSyncedAt = 0L
            )

            val childDocument1 = DocumentApi(
                id = "childDoc1_${Random.nextInt()}",
                title = "Child Document 1",
                workspaceId = workspaceId,
                parentId = childFolder1.id,
                isLocked = false,
                createdAt = 1000L,
                lastUpdatedAt = 2000L,
                lastSyncedAt = 0L
            )

            val childDocument2 = DocumentApi(
                id = "childDoc2_${Random.nextInt()}",
                title = "Child Document 2",
                workspaceId = workspaceId,
                parentId = childFolder2.id,
                isLocked = false,
                createdAt = 1000L,
                lastUpdatedAt = 2000L,
                lastSyncedAt = 0L
            )

            val deepDocument = DocumentApi(
                id = "deepDoc_${Random.nextInt()}",
                title = "Deep Document",
                workspaceId = workspaceId,
                parentId = grandchildFolder.id,
                isLocked = false,
                createdAt = 1000L,
                lastUpdatedAt = 2000L,
                lastSyncedAt = 0L
            )

            // Create all folders
            val folderResponse = client.post("/api/docs/workspace/folder") {
                contentType(ContentType.Application.Json)
                setBody(
                    SendFoldersRequest(
                        listOf(parentFolder, childFolder1, childFolder2, grandchildFolder),
                        workspaceId
                    )
                )
            }
            assertEquals(HttpStatusCode.OK, folderResponse.status)

            // Create all documents
            val documentResponse = client.post("/api/docs/workspace/document") {
                contentType(ContentType.Application.Json)
                setBody(
                    SendDocumentsRequest(
                        listOf(parentDocument, childDocument1, childDocument2, deepDocument),
                        workspaceId
                    )
                )
            }
            assertEquals(HttpStatusCode.OK, documentResponse.status)

            // Verify all items exist before deletion
            assertEquals(
                HttpStatusCode.OK,
                client.get("/api/docs/workspace/$workspaceId/folder/${parentFolder.id}").status
            )
            assertEquals(
                HttpStatusCode.OK,
                client.get("/api/docs/workspace/$workspaceId/folder/${childFolder1.id}").status
            )
            assertEquals(
                HttpStatusCode.OK,
                client.get("/api/docs/workspace/$workspaceId/folder/${childFolder2.id}").status
            )
            assertEquals(
                HttpStatusCode.OK,
                client.get("/api/docs/workspace/$workspaceId/folder/${grandchildFolder.id}").status
            )
            assertEquals(
                HttpStatusCode.OK,
                client.get("/api/docs/workspace/$workspaceId/document/${parentDocument.id}").status
            )
            assertEquals(
                HttpStatusCode.OK,
                client.get("/api/docs/workspace/$workspaceId/document/${childDocument1.id}").status
            )
            assertEquals(
                HttpStatusCode.OK,
                client.get("/api/docs/workspace/$workspaceId/document/${childDocument2.id}").status
            )
            assertEquals(
                HttpStatusCode.OK,
                client.get("/api/docs/workspace/$workspaceId/document/${deepDocument.id}").status
            )

            // Delete the parent folder - should recursively delete everything
            val deleteResponse =
                client.delete("/api/docs/workspace/$workspaceId/folder/${parentFolder.id}")
            assertEquals(HttpStatusCode.OK, deleteResponse.status)

            // Verify all folders are deleted
            assertEquals(
                HttpStatusCode.NotFound,
                client.get("/api/docs/workspace/$workspaceId/folder/${parentFolder.id}").status
            )
            assertEquals(
                HttpStatusCode.NotFound,
                client.get("/api/docs/workspace/$workspaceId/folder/${childFolder1.id}").status
            )
            assertEquals(
                HttpStatusCode.NotFound,
                client.get("/api/docs/workspace/$workspaceId/folder/${childFolder2.id}").status
            )
            assertEquals(
                HttpStatusCode.NotFound,
                client.get("/api/docs/workspace/$workspaceId/folder/${grandchildFolder.id}").status
            )

            // Verify all documents are deleted
            assertEquals(
                HttpStatusCode.NotFound,
                client.get("/api/docs/workspace/$workspaceId/document/${parentDocument.id}").status
            )
            assertEquals(
                HttpStatusCode.NotFound,
                client.get("/api/docs/workspace/$workspaceId/document/${childDocument1.id}").status
            )
            assertEquals(
                HttpStatusCode.NotFound,
                client.get("/api/docs/workspace/$workspaceId/document/${childDocument2.id}").status
            )
            assertEquals(
                HttpStatusCode.NotFound,
                client.get("/api/docs/workspace/$workspaceId/document/${deepDocument.id}").status
            )
        }

    @Test
    fun `it should be possible to delete a list of documents`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()

        // Create documents
        val document1 = DocumentApi(
            id = "docToDelete1_${Random.nextInt()}",
            title = "Document 1",
            workspaceId = workspaceId,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L
        )

        val document2 = DocumentApi(
            id = "docToDelete2_${Random.nextInt()}",
            title = "Document 2",
            workspaceId = workspaceId,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L
        )

        val document3 = DocumentApi(
            id = "docToKeep_${Random.nextInt()}",
            title = "Document 3",
            workspaceId = workspaceId,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L
        )

        // Save documents
        val createResponse = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(listOf(document1, document2, document3), workspaceId))
        }

        assertEquals(HttpStatusCode.OK, createResponse.status)

        // Verify documents exist
        val getResponse1 = client.get("/api/docs/workspace/$workspaceId/document/${document1.id}")
        assertEquals(HttpStatusCode.OK, getResponse1.status)

        val getResponse2 = client.get("/api/docs/workspace/$workspaceId/document/${document2.id}")
        assertEquals(HttpStatusCode.OK, getResponse2.status)

        val getResponse3 = client.get("/api/docs/workspace/$workspaceId/document/${document3.id}")
        assertEquals(HttpStatusCode.OK, getResponse3.status)

        // Delete documents 1 and 2
        val deleteRequest = DeleteDocumentsRequest(documentIds = listOf(document1.id, document2.id))

        val deleteResponse = client.post("/api/docs/workspace/$workspaceId/document/delete") {
            contentType(ContentType.Application.Json)
            setBody(deleteRequest)
        }

        assertEquals(HttpStatusCode.OK, deleteResponse.status)

        // Verify documents 1 and 2 are deleted
        val getAfterDelete1 =
            client.get("/api/docs/workspace/$workspaceId/document/${document1.id}")
        assertEquals(HttpStatusCode.NotFound, getAfterDelete1.status)

        val getAfterDelete2 =
            client.get("/api/docs/workspace/$workspaceId/document/${document2.id}")
        assertEquals(HttpStatusCode.NotFound, getAfterDelete2.status)

        // Verify document 3 still exists
        val getAfterDelete3 =
            client.get("/api/docs/workspace/$workspaceId/document/${document3.id}")
        assertEquals(HttpStatusCode.OK, getAfterDelete3.status)

        // Clean up
        db.deleteDocumentById(document3.id)
    }

    @Test
    fun `it should be possible to move a folder to another parent`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()

        // Create folder structure:
        // root
        // ├── folderA (will be moved)
        // │   └── childOfA
        // └── folderB (target parent)

        val folderA = FolderApi(
            id = "folderA_${Random.nextInt()}",
            title = "Folder A",
            parentId = "root",
            createdAt = Clock.System.now(),
            lastUpdatedAt = Clock.System.now(),
            workspaceId = workspaceId,
            itemCount = 0L,
        )

        val childOfA = FolderApi(
            id = "childOfA_${Random.nextInt()}",
            title = "Child of A",
            parentId = folderA.id,
            createdAt = Clock.System.now(),
            lastUpdatedAt = Clock.System.now(),
            workspaceId = workspaceId,
            itemCount = 0L,
        )

        val folderB = FolderApi(
            id = "folderB_${Random.nextInt()}",
            title = "Folder B",
            parentId = "root",
            createdAt = Clock.System.now(),
            lastUpdatedAt = Clock.System.now(),
            workspaceId = workspaceId,
            itemCount = 0L,
        )

        // Create all folders
        val createResponse = client.post("/api/docs/workspace/folder") {
            contentType(ContentType.Application.Json)
            setBody(SendFoldersRequest(listOf(folderA, childOfA, folderB), workspaceId))
        }
        assertEquals(HttpStatusCode.OK, createResponse.status)

        // Verify folderA is under root
        val folderABefore = client.get("/api/docs/workspace/$workspaceId/folder/${folderA.id}")
        assertEquals(HttpStatusCode.OK, folderABefore.status)
        val folderADataBefore = folderABefore.body<FolderApi>()
        assertEquals("root", folderADataBefore.parentId)

        // Move folderA to be under folderB
        val moveResponse =
            client.post("/api/docs/workspace/$workspaceId/folder/${folderA.id}/move") {
                contentType(ContentType.Application.Json)
                setBody(MoveFolderRequest(folderB.id))
            }
        assertEquals(HttpStatusCode.OK, moveResponse.status)

        // Verify folderA is now under folderB
        val folderAAfter = client.get("/api/docs/workspace/$workspaceId/folder/${folderA.id}")
        assertEquals(HttpStatusCode.OK, folderAAfter.status)
        val folderADataAfter = folderAAfter.body<FolderApi>()
        assertEquals(folderB.id, folderADataAfter.parentId)

        // Verify childOfA still exists and is still under folderA
        val childAfter = client.get("/api/docs/workspace/$workspaceId/folder/${childOfA.id}")
        assertEquals(HttpStatusCode.OK, childAfter.status)
        val childDataAfter = childAfter.body<FolderApi>()
        assertEquals(folderA.id, childDataAfter.parentId)

        // Verify folderB contents now include folderA
        val folderBContents =
            client.get("/api/docs/workspace/$workspaceId/folder/${folderB.id}/contents")
        assertEquals(HttpStatusCode.OK, folderBContents.status)
        val contentsData = folderBContents.body<FolderContentResponse>()
        assertTrue(contentsData.folders.any { it.id == folderA.id })
    }

    @Test
    fun `it should not be possible to move a folder into itself`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()

        val folder = FolderApi(
            id = "selfMoveFolder_${Random.nextInt()}",
            title = "Self Move Folder",
            parentId = "root",
            createdAt = Clock.System.now(),
            lastUpdatedAt = Clock.System.now(),
            workspaceId = workspaceId,
            itemCount = 0L,
        )

        // Create the folder
        val createResponse = client.post("/api/docs/workspace/folder") {
            contentType(ContentType.Application.Json)
            setBody(SendFoldersRequest(listOf(folder), workspaceId))
        }
        assertEquals(HttpStatusCode.OK, createResponse.status)

        // Try to move folder into itself
        val moveResponse =
            client.post("/api/docs/workspace/$workspaceId/folder/${folder.id}/move") {
                contentType(ContentType.Application.Json)
                setBody(MoveFolderRequest(folder.id))
            }
        assertEquals(HttpStatusCode.BadRequest, moveResponse.status)
    }

    @Test
    fun `it should not be possible to move a folder into its descendant (prevent cycle)`() =
        testApplication {
            application {
                module(db, debugMode = true)
            }

            val client = defaultClient()
            val workspaceId = Random.nextInt().toString()

            // Create folder structure:
            // root
            // └── folderA
            //     └── folderB
            //         └── folderC
            //
            // Trying to move folderA into folderC should fail (would create cycle)

            val folderA = FolderApi(
                id = "cycleTestA_${Random.nextInt()}",
                title = "Folder A",
                parentId = "root",
                createdAt = Clock.System.now(),
                lastUpdatedAt = Clock.System.now(),
                workspaceId = workspaceId,
                itemCount = 0L,
            )

            val folderB = FolderApi(
                id = "cycleTestB_${Random.nextInt()}",
                title = "Folder B",
                parentId = folderA.id,
                createdAt = Clock.System.now(),
                lastUpdatedAt = Clock.System.now(),
                workspaceId = workspaceId,
                itemCount = 0L,
            )

            val folderC = FolderApi(
                id = "cycleTestC_${Random.nextInt()}",
                title = "Folder C",
                parentId = folderB.id,
                createdAt = Clock.System.now(),
                lastUpdatedAt = Clock.System.now(),
                workspaceId = workspaceId,
                itemCount = 0L,
            )

            // Create all folders
            val createResponse = client.post("/api/docs/workspace/folder") {
                contentType(ContentType.Application.Json)
                setBody(SendFoldersRequest(listOf(folderA, folderB, folderC), workspaceId))
            }
            assertEquals(HttpStatusCode.OK, createResponse.status)

            // Try to move folderA into folderC (its grandchild) - should fail
            val moveResponse =
                client.post("/api/docs/workspace/$workspaceId/folder/${folderA.id}/move") {
                    contentType(ContentType.Application.Json)
                    setBody(MoveFolderRequest(folderC.id))
                }
            assertEquals(moveResponse.status, HttpStatusCode.BadRequest)

            // Verify folderA is still under root (not moved)
            val folderAAfter = client.get("/api/docs/workspace/$workspaceId/folder/${folderA.id}")
            assertEquals(HttpStatusCode.OK, folderAAfter.status)
            val folderAData = folderAAfter.body<FolderApi>()
            assertEquals("root", folderAData.parentId)

            // Try to move folderA into folderB (its child) - should also fail
            val moveResponse2 =
                client.post("/api/docs/workspace/$workspaceId/folder/${folderA.id}/move") {
                    contentType(ContentType.Application.Json)
                    setBody(MoveFolderRequest(folderB.id))
                }
            assertEquals(moveResponse2.status, HttpStatusCode.BadRequest)
        }

    @Test
    fun `it should be possible to favorite and unfavorite a document for a user`() =
        testApplication {
            application {
                module(db, debugMode = true)
            }

            val client = defaultClient()
            val email = "favorite_test_${Random.nextInt(10000)}@test.com"
            val password = "testpassword123&"

            // Register a user to get a consistent user ID
            val registerResponse = client.post("/api/auth/register") {
                contentType(ContentType.Application.Json)
                setBody(
                    db.verifiedRegisterRequest(
                        workspaceName = "Test Workspace",
                        name = "Test User",
                        email = email,
                        username = email.substringBefore("@"),
                        password = password,
                    )
                )
            }
            assertEquals(HttpStatusCode.Created, registerResponse.status)

            // Login to get access token
            val loginResponse = client.post("/api/auth/login") {
                contentType(ContentType.Application.Json)
                setBody(io.writeopia.sdk.serialization.data.auth.LoginRequest(email, password))
            }
            assertEquals(HttpStatusCode.OK, loginResponse.status)
            val authResponse = loginResponse.body<io.writeopia.sdk.serialization.data.auth.AuthResponse>()
            val accessToken = authResponse.accessToken!!

            // Get the workspace ID
            val getWorkspacesResponse = client.get("/api/workspace/user/email/$email") {
                contentType(ContentType.Application.Json)
            }
            assertEquals(HttpStatusCode.OK, getWorkspacesResponse.status)
            val workspaces = getWorkspacesResponse.body<List<io.writeopia.sdk.serialization.data.WorkspaceApi>>()
            val workspaceId = workspaces.first().id

            // Create a document
            val document = DocumentApi(
                id = "favoriteDoc_${Random.nextInt()}",
                title = "Favorite Test Document",
                workspaceId = workspaceId,
                parentId = "root",
                isLocked = false,
                createdAt = 1000L,
                lastUpdatedAt = 2000L,
                lastSyncedAt = 0L,
            )

            val createResponse = client.post("/api/docs/workspace/document") {
                contentType(ContentType.Application.Json)
                headers {
                    append("X-Forwarded-Authorization", "Bearer $accessToken")
                }
                setBody(SendDocumentsRequest(listOf(document), workspaceId))
            }
            assertEquals(HttpStatusCode.OK, createResponse.status)

            // Verify user has no favorites initially
            val getInitialFavorites = client.get("/api/docs/workspace/$workspaceId/user/favorites") {
                header("X-Forwarded-Authorization", "Bearer $accessToken")
            }
            assertEquals(HttpStatusCode.OK, getInitialFavorites.status)
            val initialFavorites = getInitialFavorites.body<List<String>>()
            assertFalse(initialFavorites.contains(document.id))

            // Favorite the document
            val favoriteResponse =
                client.post("/api/docs/workspace/$workspaceId/document/${document.id}/favorite") {
                    contentType(ContentType.Application.Json)
                    headers {
                        append("X-Forwarded-Authorization", "Bearer $accessToken")
                    }
                    setBody(FavoriteDocumentRequest(true))
                }
            assertEquals(HttpStatusCode.OK, favoriteResponse.status)

            // Verify document is now in user's favorites
            val getAfterFavorite = client.get("/api/docs/workspace/$workspaceId/user/favorites") {
                header("X-Forwarded-Authorization", "Bearer $accessToken")
            }
            assertEquals(HttpStatusCode.OK, getAfterFavorite.status)
            val favoritesAfter = getAfterFavorite.body<List<String>>()
            assertTrue(favoritesAfter.contains(document.id))

            // The listings carry this user's favorite, not the column sent with the document.
            val diffAfterFavorite = client.post("/api/docs/workspace/diff") {
                contentType(ContentType.Application.Json)
                header("X-Forwarded-Authorization", "Bearer $accessToken")
                setBody(WorkspaceDiffRequest(workspaceId, 0L))
            }.body<WorkspaceDiffResponse>()
            assertTrue(diffAfterFavorite.documents.first { it.id == document.id }.isFavorite)

            // Unfavorite the document
            val unfavoriteResponse =
                client.post("/api/docs/workspace/$workspaceId/document/${document.id}/favorite") {
                    contentType(ContentType.Application.Json)
                    headers {
                        append("X-Forwarded-Authorization", "Bearer $accessToken")
                    }
                    setBody(FavoriteDocumentRequest(false))
                }
            assertEquals(HttpStatusCode.OK, unfavoriteResponse.status)

            // Verify document is no longer in user's favorites
            val getAfterUnfavorite = client.get("/api/docs/workspace/$workspaceId/user/favorites") {
                header("X-Forwarded-Authorization", "Bearer $accessToken")
            }
            assertEquals(HttpStatusCode.OK, getAfterUnfavorite.status)
            val favoritesAfterUnfavorite = getAfterUnfavorite.body<List<String>>()
            assertFalse(favoritesAfterUnfavorite.contains(document.id))

            val diffAfterUnfavorite = client.post("/api/docs/workspace/diff") {
                contentType(ContentType.Application.Json)
                header("X-Forwarded-Authorization", "Bearer $accessToken")
                setBody(WorkspaceDiffRequest(workspaceId, 0L))
            }.body<WorkspaceDiffResponse>()
            assertFalse(diffAfterUnfavorite.documents.first { it.id == document.id }.isFavorite)

            // Cleanup
            db.deleteUserByEmail(email)
        }

    @Test
    fun `it should return 404 when favoriting a non-existent document`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()

        val favoriteResponse =
            client.post("/api/docs/workspace/$workspaceId/document/nonExistentDoc/favorite") {
                contentType(ContentType.Application.Json)
                setBody(FavoriteDocumentRequest(true))
            }
        assertEquals(HttpStatusCode.NotFound, favoriteResponse.status)
    }

    @Test
    fun `it should be possible to clone multiple documents`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()

        // Create content for documents
        val content1: Map<String, StoryStepApi> = mapOf(
            Rank.at(0) to StoryStep(id = "step1", type = StoryTypes.TEXT.type, text = "message1"),
            Rank.at(1) to StoryStep(id = "step2", type = StoryTypes.TEXT.type, text = "message2"),
        ).mapValues { (position, step) ->
            step.toApi(position)
        }

        val content2: Map<String, StoryStepApi> = mapOf(
            Rank.at(0) to StoryStep(id = "step3", type = StoryTypes.TEXT.type, text = "content A"),
        ).mapValues { (position, step) ->
            step.toApi(position)
        }

        // Create documents to clone
        val document1 = DocumentApi(
            id = "docToClone1_${Random.nextInt()}",
            title = "Document To Clone 1",
            workspaceId = workspaceId,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L,
            content = content1.values.toList()
        )

        val document2 = DocumentApi(
            id = "docToClone2_${Random.nextInt()}",
            title = "Document To Clone 2",
            workspaceId = workspaceId,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L,
            content = content2.values.toList()
        )

        // Save documents
        val createResponse = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(listOf(document1, document2), workspaceId))
        }
        assertEquals(HttpStatusCode.OK, createResponse.status)

        // Clone the documents
        val cloneRequest = CloneDocumentsRequest(documentIds = listOf(document1.id, document2.id))

        val cloneResponse = client.post("/api/docs/workspace/$workspaceId/document/clone") {
            contentType(ContentType.Application.Json)
            setBody(cloneRequest)
        }
        assertEquals(HttpStatusCode.Created, cloneResponse.status)

        val clonedDocuments = cloneResponse.body<List<DocumentApi>>()

        // Verify we got 2 cloned documents
        assertEquals(2, clonedDocuments.size)

        // Find cloned documents by their original titles
        val clonedDoc1 = clonedDocuments.find { it.title == "Document To Clone 1 (Copy)" }
        val clonedDoc2 = clonedDocuments.find { it.title == "Document To Clone 2 (Copy)" }

        // Verify cloned documents exist and have correct properties
        assertTrue(clonedDoc1 != null)
        assertTrue(clonedDoc2 != null)

        // Verify cloned documents have different IDs from originals
        assertTrue(clonedDoc1!!.id != document1.id)
        assertTrue(clonedDoc2!!.id != document2.id)

        // Verify cloned documents have the same parentId and workspaceId
        assertEquals(document1.parentId, clonedDoc1.parentId)
        assertEquals(document2.parentId, clonedDoc2.parentId)
        assertEquals(workspaceId, clonedDoc1.workspaceId)
        assertEquals(workspaceId, clonedDoc2.workspaceId)

        // Verify cloned document 1 has content with new IDs
        assertEquals(2, clonedDoc1.content.size)
        val clonedStep1 = clonedDoc1.content.find { it.text == "message1" }
        val clonedStep2 = clonedDoc1.content.find { it.text == "message2" }
        assertTrue(clonedStep1 != null)
        assertTrue(clonedStep2 != null)
        assertTrue(clonedStep1!!.id != "step1") // ID should be different
        assertTrue(clonedStep2!!.id != "step2") // ID should be different

        // Verify cloned document 2 has content with new IDs
        assertEquals(1, clonedDoc2.content.size)
        val clonedStep3 = clonedDoc2.content.find { it.text == "content A" }
        assertTrue(clonedStep3 != null)
        assertTrue(clonedStep3!!.id != "step3") // ID should be different

        // Verify cloned documents can be retrieved
        val getCloned1 = client.get("/api/docs/workspace/$workspaceId/document/${clonedDoc1.id}")
        assertEquals(HttpStatusCode.OK, getCloned1.status)

        val getCloned2 = client.get("/api/docs/workspace/$workspaceId/document/${clonedDoc2.id}")
        assertEquals(HttpStatusCode.OK, getCloned2.status)

        // Verify original documents still exist
        val getOriginal1 = client.get("/api/docs/workspace/$workspaceId/document/${document1.id}")
        assertEquals(HttpStatusCode.OK, getOriginal1.status)

        val getOriginal2 = client.get("/api/docs/workspace/$workspaceId/document/${document2.id}")
        assertEquals(HttpStatusCode.OK, getOriginal2.status)

        // Clean up
        db.deleteDocumentById(document1.id)
        db.deleteDocumentById(document2.id)
        db.deleteDocumentById(clonedDoc1.id)
        db.deleteDocumentById(clonedDoc2.id)
    }

    @Test
    fun `it should return empty list when cloning non-existent documents`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()

        val cloneRequest =
            CloneDocumentsRequest(documentIds = listOf("nonExistent1", "nonExistent2"))

        val cloneResponse = client.post("/api/docs/workspace/$workspaceId/document/clone") {
            contentType(ContentType.Application.Json)
            setBody(cloneRequest)
        }
        assertEquals(HttpStatusCode.Created, cloneResponse.status)

        val clonedDocuments = cloneResponse.body<List<DocumentApi>>()
        assertEquals(0, clonedDocuments.size)
    }

    @Test
    fun `it should return bad request when cloning with empty document list`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()

        val cloneRequest = CloneDocumentsRequest(documentIds = emptyList())

        val cloneResponse = client.post("/api/docs/workspace/$workspaceId/document/clone") {
            contentType(ContentType.Application.Json)
            setBody(cloneRequest)
        }
        assertEquals(HttpStatusCode.BadRequest, cloneResponse.status)
    }

    @Test
    fun `it should be possible to search documents by title`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()

        // Create documents with different titles
        val document1 = DocumentApi(
            id = "searchDoc1_${Random.nextInt()}",
            title = "Meeting Notes for Project Alpha",
            workspaceId = workspaceId,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L
        )

        val document2 = DocumentApi(
            id = "searchDoc2_${Random.nextInt()}",
            title = "Project Alpha Requirements",
            workspaceId = workspaceId,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L
        )

        val document3 = DocumentApi(
            id = "searchDoc3_${Random.nextInt()}",
            title = "Unrelated Document",
            workspaceId = workspaceId,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L
        )

        // Save documents
        val createResponse = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(listOf(document1, document2, document3), workspaceId))
        }
        assertEquals(HttpStatusCode.OK, createResponse.status)

        // Search for "Alpha" - should return document1 and document2
        val searchResponse = client.get("/api/docs/workspace/$workspaceId/document/search?q=Alpha")
        assertEquals(HttpStatusCode.OK, searchResponse.status)

        val searchResults = searchResponse.body<SearchResponse>().documents
        assertEquals(2, searchResults.size)
        assertTrue(searchResults.any { it.id == document1.id })
        assertTrue(searchResults.any { it.id == document2.id })
        assertFalse(searchResults.any { it.id == document3.id })

        // Clean up
        db.deleteDocumentById(document1.id)
        db.deleteDocumentById(document2.id)
        db.deleteDocumentById(document3.id)
    }

    @Test
    fun `search should return empty list when no documents match`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()

        // Create a document
        val document = DocumentApi(
            id = "searchNoMatch_${Random.nextInt()}",
            title = "Some Document Title",
            workspaceId = workspaceId,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L
        )

        val createResponse = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(listOf(document), workspaceId))
        }
        assertEquals(HttpStatusCode.OK, createResponse.status)

        // Search for something that doesn't exist
        val searchResponse =
            client.get("/api/docs/workspace/$workspaceId/document/search?q=NonExistentTerm")
        assertEquals(HttpStatusCode.OK, searchResponse.status)

        val searchResults = searchResponse.body<SearchResponse>().documents
        assertEquals(0, searchResults.size)

        // Clean up
        db.deleteDocumentById(document.id)
    }

    @Test
    fun `search should return bad request when query parameter is missing`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()

        // Search without query parameter
        val searchResponse = client.get("/api/docs/workspace/$workspaceId/document/search")
        assertEquals(HttpStatusCode.BadRequest, searchResponse.status)
    }

    @Test
    fun `search should be case insensitive`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()

        val document = DocumentApi(
            id = "searchCaseDoc_${Random.nextInt()}",
            title = "Important Meeting Notes",
            workspaceId = workspaceId,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L
        )

        val createResponse = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(listOf(document), workspaceId))
        }
        assertEquals(HttpStatusCode.OK, createResponse.status)

        // Search with lowercase
        val searchLower = client.get("/api/docs/workspace/$workspaceId/document/search?q=meeting")
        assertEquals(HttpStatusCode.OK, searchLower.status)
        val resultsLower = searchLower.body<SearchResponse>().documents
        assertTrue(resultsLower.any { it.id == document.id })

        // Search with uppercase
        val searchUpper = client.get("/api/docs/workspace/$workspaceId/document/search?q=MEETING")
        assertEquals(HttpStatusCode.OK, searchUpper.status)
        val resultsUpper = searchUpper.body<SearchResponse>().documents
        assertTrue(resultsUpper.any { it.id == document.id })

        // Clean up
        db.deleteDocumentById(document.id)
    }

    @Test
    fun `search should only return documents from the specified workspace`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId1 = "workspace1_${Random.nextInt()}"
        val workspaceId2 = "workspace2_${Random.nextInt()}"

        // Create document in workspace 1
        val document1 = DocumentApi(
            id = "searchWs1Doc_${Random.nextInt()}",
            title = "Shared Project Notes",
            workspaceId = workspaceId1,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L
        )

        // Create document in workspace 2 with similar title
        val document2 = DocumentApi(
            id = "searchWs2Doc_${Random.nextInt()}",
            title = "Shared Project Updates",
            workspaceId = workspaceId2,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L
        )

        // Save documents
        val createResponse1 = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(listOf(document1), workspaceId1))
        }
        assertEquals(HttpStatusCode.OK, createResponse1.status)

        val createResponse2 = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(listOf(document2), workspaceId2))
        }
        assertEquals(HttpStatusCode.OK, createResponse2.status)

        // Search in workspace 1 - should only return document1
        val searchResponse1 =
            client.get("/api/docs/workspace/$workspaceId1/document/search?q=Shared")
        assertEquals(HttpStatusCode.OK, searchResponse1.status)
        val results1 = searchResponse1.body<SearchResponse>().documents
        assertEquals(1, results1.size)
        assertEquals(document1.id, results1.first().id)

        // Search in workspace 2 - should only return document2
        val searchResponse2 =
            client.get("/api/docs/workspace/$workspaceId2/document/search?q=Shared")
        assertEquals(HttpStatusCode.OK, searchResponse2.status)
        val results2 = searchResponse2.body<SearchResponse>().documents
        assertEquals(1, results2.size)
        assertEquals(document2.id, results2.first().id)

        // Clean up
        db.deleteDocumentById(document1.id)
        db.deleteDocumentById(document2.id)
    }

    @Test
    fun `search finds documents by the words inside them, with the matching step as a snippet`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()
        val suffix = Random.nextInt()

        val byContent = DocumentApi(
            id = "searchContentDoc_$suffix",
            title = "Weekly Notes",
            workspaceId = workspaceId,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L,
            content = listOf(
                StoryStep(id = "intro_$suffix", type = StoryTypes.TEXT.type, text = "Plain introduction").toApi(Rank.at(1)),
                StoryStep(id = "hit_$suffix", type = StoryTypes.TEXT.type, text = "Remember the zebrafish samples").toApi(Rank.at(2)),
            )
        )
        val byTitle = DocumentApi(
            id = "searchTitleDoc_$suffix",
            title = "Zebrafish lab",
            workspaceId = workspaceId,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L,
            content = listOf(
                StoryStep(id = "other_$suffix", type = StoryTypes.TEXT.type, text = "Nothing to see").toApi(Rank.at(1)),
            )
        )
        val unrelated = byTitle.copy(id = "searchUnrelatedDoc_$suffix", title = "Unrelated", content = emptyList())

        val createResponse = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(listOf(byContent, byTitle, unrelated), workspaceId))
        }
        assertEquals(HttpStatusCode.OK, createResponse.status)

        val response = client.get("/api/docs/workspace/$workspaceId/document/search?q=zebra")
        assertEquals(HttpStatusCode.OK, response.status)
        val results = response.body<SearchResponse>().documents

        assertEquals(setOf(byContent.id, byTitle.id), results.map { it.id }.toSet())
        // The document found by its words carries the matching step, and only it.
        val contentHit = results.first { it.id == byContent.id }
        assertEquals(listOf("Remember the zebrafish samples"), contentHit.content.map { it.text })
        assertEquals(Rank.at(2), contentHit.content.single().position)
        // The one found by its title alone carries no content.
        assertTrue(results.first { it.id == byTitle.id }.content.isEmpty())

        // "Weekly Notes" has no "notes" in its body: found by title only, so no snippet.
        val titleOnly = client.get("/api/docs/workspace/$workspaceId/document/search?q=notes")
        val titleOnlyResults = titleOnly.body<SearchResponse>().documents
        assertEquals(listOf(byContent.id), titleOnlyResults.map { it.id })
        assertTrue(titleOnlyResults.single().content.isEmpty())

        // Symbols only: nothing to search inside the documents, the title search still answers.
        val symbols = client.get("/api/docs/workspace/$workspaceId/document/search?q=%26%26%26")
        assertEquals(HttpStatusCode.OK, symbols.status)
        assertTrue(symbols.body<SearchResponse>().documents.isEmpty())

        // Clean up
        db.deleteDocumentById(byContent.id, byTitle.id, unrelated.id)
    }

    @Test
    fun `a document matched by its title and its words is returned once, with the snippet`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()
        val suffix = Random.nextInt()

        val document = DocumentApi(
            id = "searchBothDoc_$suffix",
            title = "Marathon training",
            workspaceId = workspaceId,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L,
            content = listOf(
                StoryStep(id = "plan_$suffix", type = StoryTypes.TEXT.type, text = "Marathon in October").toApi(Rank.at(1)),
            )
        )

        val createResponse = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(listOf(document), workspaceId))
        }
        assertEquals(HttpStatusCode.OK, createResponse.status)

        val response = client.get("/api/docs/workspace/$workspaceId/document/search?q=marathon")
        assertEquals(HttpStatusCode.OK, response.status)
        val results = response.body<SearchResponse>().documents

        assertEquals(listOf(document.id), results.map { it.id })
        assertEquals(listOf("Marathon in October"), results.single().content.map { it.text })

        // Clean up
        db.deleteDocumentById(document.id)
    }

    @Test
    fun `search should not return deleted documents`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()

        val document = DocumentApi(
            id = "searchDeletedDoc_${Random.nextInt()}",
            title = "Document To Be Deleted",
            workspaceId = workspaceId,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L
        )

        // Save document
        val createResponse = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(listOf(document), workspaceId))
        }
        assertEquals(HttpStatusCode.OK, createResponse.status)

        // Verify document is searchable
        val searchBefore = client.get("/api/docs/workspace/$workspaceId/document/search?q=Deleted")
        assertEquals(HttpStatusCode.OK, searchBefore.status)
        val resultsBefore = searchBefore.body<SearchResponse>().documents
        assertEquals(1, resultsBefore.size)

        // Delete the document
        val deleteResponse = client.post("/api/docs/workspace/$workspaceId/document/delete") {
            contentType(ContentType.Application.Json)
            setBody(DeleteDocumentsRequest(documentIds = listOf(document.id)))
        }
        assertEquals(HttpStatusCode.OK, deleteResponse.status)

        // Verify document is no longer searchable
        val searchAfter = client.get("/api/docs/workspace/$workspaceId/document/search?q=Deleted")
        assertEquals(HttpStatusCode.OK, searchAfter.status)
        val resultsAfter = searchAfter.body<SearchResponse>().documents
        assertEquals(0, resultsAfter.size)
    }

    @Test
    fun `search should find documents with partial title match`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()

        val document = DocumentApi(
            id = "searchPartialDoc_${Random.nextInt()}",
            title = "Quarterly Business Review 2024",
            workspaceId = workspaceId,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L
        )

        val createResponse = client.post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(listOf(document), workspaceId))
        }
        assertEquals(HttpStatusCode.OK, createResponse.status)

        // Search with partial match at beginning
        val searchBegin = client.get("/api/docs/workspace/$workspaceId/document/search?q=Quarterly")
        assertEquals(HttpStatusCode.OK, searchBegin.status)
        assertTrue(searchBegin.body<SearchResponse>().documents.any { it.id == document.id })

        // Search with partial match in middle
        val searchMiddle = client.get("/api/docs/workspace/$workspaceId/document/search?q=Business")
        assertEquals(HttpStatusCode.OK, searchMiddle.status)
        assertTrue(searchMiddle.body<SearchResponse>().documents.any { it.id == document.id })

        // Search with partial match at end
        val searchEnd = client.get("/api/docs/workspace/$workspaceId/document/search?q=2024")
        assertEquals(HttpStatusCode.OK, searchEnd.status)
        assertTrue(searchEnd.body<SearchResponse>().documents.any { it.id == document.id })

        // Clean up
        db.deleteDocumentById(document.id)
    }

    @Test
    fun `it should be possible to upload document header image`() = testApplication {
        application {
            module(db, debugMode = true)
        }

        val client = defaultClient()
        val workspace = Random.nextInt().toString()
        val docId = "test_doc_header_${Random.nextInt()}"

        val now = System.currentTimeMillis()
        db.documentEntityQueries.insert(
            id = docId,
            title = "Test Note for Header",
            created_at = now,
            last_updated_at = now,
            last_synced = now,
            workspace_id = workspace,
            favorite = false,
            parent_document_id = "root",
            icon = null,
            icon_tint = null,
            is_locked = false,
            company_id = null,
            deleted = false,
            published = false
        )

        val response = client.submitFormWithBinaryData(
            url = "/api/docs/workspace/$workspace/document/$docId/header",
            formData = formData {
                append(
                    key = "image",
                    value = byteArrayOf(1, 2, 3, 4),
                    headers = Headers.build {
                        append(HttpHeaders.ContentType, "image/png")
                        append(HttpHeaders.ContentDisposition, "filename=\"test.png\"")
                    }
                )
            }
        )

        assertEquals(HttpStatusCode.OK, response.status)

        val updatedDoc = db.documentEntityQueries.selectById(
            id = docId,
            workspace_id = workspace
        ).executeAsOne()

        assertTrue(updatedDoc.header_image != null && updatedDoc.header_image!!.isNotEmpty())
        assertTrue(updatedDoc.last_updated_at >= now)
        assertTrue(updatedDoc.last_synced >= now)

        db.deleteDocumentById(docId)
    }
}
