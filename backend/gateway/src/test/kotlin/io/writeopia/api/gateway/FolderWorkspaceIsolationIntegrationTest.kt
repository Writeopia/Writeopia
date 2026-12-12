@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.gateway

import io.ktor.client.call.body
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.writeopia.api.documents.documents.repository.deleteDocumentById
import io.writeopia.api.documents.documents.repository.getDocumentById
import io.writeopia.api.geteway.module
import io.writeopia.databse.configurePersistence
import io.writeopia.sdk.models.api.request.documents.FolderDiffRequest
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.serialization.data.DocumentApi
import io.writeopia.sdk.serialization.data.FolderApi
import io.writeopia.sdk.serialization.extensions.toApi
import io.writeopia.sdk.serialization.json.SendDocumentsRequest
import io.writeopia.sdk.serialization.json.SendFoldersRequest
import io.writeopia.sdk.serialization.response.FolderContentResponse
import io.writeopia.sdk.utils.iterables.Rank
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * A folder's contents are looked up by parent id, and the root ("root") is shared by every
 * workspace: each route must answer only the items of the workspace in its path, and a folder id
 * from another workspace must find nothing of that workspace.
 */
class FolderWorkspaceIsolationIntegrationTest {

    private val db = configurePersistence()

    private fun document(id: String, workspaceId: String, parentId: String) = DocumentApi(
        id = id,
        title = "Document $id",
        workspaceId = workspaceId,
        parentId = parentId,
        isLocked = false,
        createdAt = 1000L,
        lastUpdatedAt = 2000L,
        lastSyncedAt = 0L,
        content = listOf(StoryStep(type = StoryTypes.TEXT.type, text = "secret of $id").toApi(Rank.at(0)))
    )

    private fun folder(id: String, workspaceId: String, parentId: String = "root") = FolderApi(
        id = id,
        title = "Folder $id",
        parentId = parentId,
        createdAt = Clock.System.now(),
        lastUpdatedAt = Clock.System.now(),
        workspaceId = workspaceId,
        itemCount = 0L,
    )

    private suspend fun ApplicationTestBuilder.saveDocuments(workspaceId: String, vararg documents: DocumentApi) {
        val response = defaultClient().post("/api/docs/workspace/document") {
            contentType(ContentType.Application.Json)
            setBody(SendDocumentsRequest(documents.toList(), workspaceId))
        }
        assertEquals(HttpStatusCode.OK, response.status)
    }

    private suspend fun ApplicationTestBuilder.saveFolders(workspaceId: String, vararg folders: FolderApi) {
        val response = defaultClient().post("/api/docs/workspace/folder") {
            contentType(ContentType.Application.Json)
            setBody(SendFoldersRequest(folders.toList(), workspaceId))
        }
        assertEquals(HttpStatusCode.OK, response.status)
    }

    /** Ids and texts of the documents an answer carries, or none when it is not a list of them. */
    private suspend fun HttpResponse.documentIds(): List<String> =
        if (status == HttpStatusCode.OK) body<List<DocumentApi>>().map { it.id } else emptyList()

    @Test
    fun `the contents of the root are only those of the workspace asked`() = testApplication {
        application { module(db, debugMode = true) }
        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()
        val otherWorkspaceId = Random.nextInt().toString()
        val mine = document("mine_${Random.nextInt()}", workspaceId, "root")
        val theirs = document("theirs_${Random.nextInt()}", otherWorkspaceId, "root")
        val theirFolder = folder("theirFolder_${Random.nextInt()}", otherWorkspaceId)
        saveDocuments(workspaceId, mine)
        saveDocuments(otherWorkspaceId, theirs)
        saveFolders(otherWorkspaceId, theirFolder)

        val contents = client.get("/api/docs/workspace/$workspaceId/folder/root/contents")
            .body<FolderContentResponse>()

        assertTrue(contents.documents.any { it.id == mine.id })
        assertTrue(contents.documents.none { it.id == theirs.id })
        assertTrue(contents.folders.none { it.id == theirFolder.id })

        db.deleteDocumentById(mine.id, theirs.id)
    }

    @Test
    fun `a folder of another workspace shows nothing of it`() = testApplication {
        application { module(db, debugMode = true) }
        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()
        val otherWorkspaceId = Random.nextInt().toString()
        val theirFolder = folder("theirFolder_${Random.nextInt()}", otherWorkspaceId)
        val theirSubfolder = folder("theirSub_${Random.nextInt()}", otherWorkspaceId, parentId = theirFolder.id)
        val theirs = document("theirs_${Random.nextInt()}", otherWorkspaceId, theirFolder.id)
        saveFolders(otherWorkspaceId, theirFolder, theirSubfolder)
        saveDocuments(otherWorkspaceId, theirs)

        val contents = client.get("/api/docs/workspace/$workspaceId/folder/${theirFolder.id}/contents")
            .body<FolderContentResponse>()
        assertTrue(contents.documents.isEmpty())
        assertTrue(contents.folders.isEmpty())

        val diff = client.post("/api/docs/workspace/document/folder/diff") {
            contentType(ContentType.Application.Json)
            setBody(FolderDiffRequest(folderId = theirFolder.id, workspaceId = workspaceId, lastFolderSync = 0L))
        }.body<FolderContentResponse>()
        assertTrue(diff.documents.isEmpty())
        assertTrue(diff.folders.isEmpty())

        // The owner still sees them.
        val own = client.get("/api/docs/workspace/$otherWorkspaceId/folder/${theirFolder.id}/contents")
            .body<FolderContentResponse>()
        assertEquals(listOf(theirs.id), own.documents.map { it.id })
        assertEquals(listOf(theirSubfolder.id), own.folders.map { it.id })

        db.deleteDocumentById(theirs.id)
    }

    @Test
    fun `the documents by parent are only those of the workspace asked`() = testApplication {
        application { module(db, debugMode = true) }
        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()
        val otherWorkspaceId = Random.nextInt().toString()
        val mine = document("mine_${Random.nextInt()}", workspaceId, "root")
        val theirs = document("theirs_${Random.nextInt()}", otherWorkspaceId, "root")
        saveDocuments(workspaceId, mine)
        saveDocuments(otherWorkspaceId, theirs)

        val ids = client.get("/api/docs/workspace/$workspaceId/document/parent/root").documentIds()

        assertTrue(mine.id in ids)
        assertTrue(theirs.id !in ids)

        db.deleteDocumentById(mine.id, theirs.id)
    }

    @Test
    fun `deleting a folder leaves the documents another workspace put under its id`() = testApplication {
        application { module(db, debugMode = true) }
        val client = defaultClient()
        val workspaceId = Random.nextInt().toString()
        val otherWorkspaceId = Random.nextInt().toString()
        val myFolder = folder("myFolder_${Random.nextInt()}", workspaceId)
        val mine = document("mine_${Random.nextInt()}", workspaceId, myFolder.id)
        // Only the parent id ties it to the folder: it belongs to the other workspace.
        val theirs = document("theirs_${Random.nextInt()}", otherWorkspaceId, myFolder.id)
        saveFolders(workspaceId, myFolder)
        saveDocuments(workspaceId, mine)
        saveDocuments(otherWorkspaceId, theirs)

        val response = client.delete("/api/docs/workspace/$workspaceId/folder/${myFolder.id}")
        assertEquals(HttpStatusCode.OK, response.status)

        assertEquals(null, db.getDocumentById(mine.id, workspaceId))
        assertNotNull(db.getDocumentById(theirs.id, otherWorkspaceId))

        db.deleteDocumentById(mine.id, theirs.id)
    }
}
