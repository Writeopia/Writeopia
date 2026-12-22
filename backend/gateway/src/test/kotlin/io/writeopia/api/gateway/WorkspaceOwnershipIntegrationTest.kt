@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.gateway

import io.ktor.client.call.body
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.writeopia.api.documents.documents.DocumentsService
import io.writeopia.api.documents.documents.repository.allDocumentTagsByWorkspaceId
import io.writeopia.api.documents.documents.repository.getDocumentWithContentById
import io.writeopia.api.documents.documents.repository.getFolderById
import io.writeopia.api.geteway.module
import io.writeopia.databse.configurePersistence
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.serialization.data.DocumentApi
import io.writeopia.sdk.serialization.data.DocumentTagApi
import io.writeopia.sdk.serialization.data.FolderApi
import io.writeopia.sdk.serialization.extensions.toApi
import io.writeopia.sdk.serialization.json.SendDocumentTagsRequest
import io.writeopia.sdk.serialization.json.SendDocumentsRequest
import io.writeopia.sdk.serialization.json.SendFoldersRequest
import io.writeopia.sdk.serialization.request.DeleteDocumentsRequest
import io.writeopia.sdk.serialization.request.LinkCardDescriptionRequest
import io.writeopia.sdk.serialization.request.StoryStepChangeApi
import io.writeopia.sdk.serialization.request.StoryStepSyncRequest
import io.writeopia.sdk.serialization.request.UpsertDocumentRequest
import io.writeopia.sdk.serialization.response.StoryStepSyncResponse
import io.writeopia.sdk.utils.iterables.Rank
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * The ids of documents, folders, tags and steps are made by the clients, and the ones of a
 * published document are public: sending the id of another workspace's item must never change it,
 * delete it, move it here nor answer with what it holds.
 */
class WorkspaceOwnershipIntegrationTest {

    private val db = configurePersistence()

    private val mine = "mine_${UUID.randomUUID()}"
    private val theirs = "theirs_${UUID.randomUUID()}"

    private val theirDocument = "doc_${UUID.randomUUID()}"
    private val theirStep = "step_${UUID.randomUUID()}"

    @AfterTest
    fun tearDown() {
        listOf(mine, theirs).forEach { workspaceId ->
            val ids = db.documentEntityQueries.selectAllIdsByWorkspaceId(workspaceId).executeAsList()
            if (ids.isNotEmpty()) db.storyStepEntityQueries.deleteByDocumentIds(ids)
            db.documentEntityQueries.hardDeleteByWorkspaceId(workspaceId)
            db.folderEntityQueries.deleteByWorkspace(workspaceId)
            db.documentTagEntityQueries.deleteByWorkspace(workspaceId)
        }
    }

    private fun step(id: String, text: String, parentId: String? = null) =
        StoryStep(id = id, type = StoryTypes.TEXT.type, text = text, parentId = parentId, lastUpdatedAt = 5_000L)
            .toApi(Rank.at(0))

    private fun document(id: String, workspaceId: String, title: String, stepId: String, text: String = title) =
        DocumentApi(
            id = id,
            title = title,
            workspaceId = workspaceId,
            parentId = "root",
            isLocked = false,
            createdAt = 1000L,
            lastUpdatedAt = 2000L,
            lastSyncedAt = 0L,
            content = listOf(step(stepId, text))
        )

    private suspend inline fun <reified T> ApplicationTestBuilder.send(path: String, body: T): HttpResponse =
        defaultClient().post(path) {
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    private suspend fun ApplicationTestBuilder.saveTheirDocument() {
        application { module(db, debugMode = true) }
        val request = SendDocumentsRequest(listOf(document(theirDocument, theirs, "Secret", theirStep)), theirs)
        assertEquals(HttpStatusCode.OK, send("/api/docs/workspace/document", request).status)
        assertTheirsUntouched()
    }

    private suspend fun assertTheirsUntouched() {
        val document = assertNotNull(db.getDocumentWithContentById(theirDocument, theirs))
        assertEquals("Secret", document.title)
        assertEquals(listOf(theirStep to "Secret"), document.content.values.map { it.id to it.text })
        assertTrue(document.content.values.single().steps.isEmpty())
        assertNull(db.getDocumentWithContentById(theirDocument, mine))
    }

    private fun sync(documentId: String, vararg changes: StoryStepChangeApi, deletions: List<String> = emptyList()) =
        StoryStepSyncRequest(
            documentId = documentId,
            workspaceId = mine,
            lastSyncTimestamp = 0L,
            requestTimestamp = Clock.System.now().toEpochMilliseconds(),
            changes = changes.toList(),
            deletions = deletions,
        )

    @Test
    fun `deleting documents leaves the ones of another workspace`() = testApplication {
        saveTheirDocument()
        val own = "doc_${UUID.randomUUID()}"
        send("/api/docs/workspace/document", SendDocumentsRequest(listOf(document(own, mine, "Mine", "step_$own")), mine))

        val response = send(
            "/api/docs/workspace/$mine/document/delete",
            DeleteDocumentsRequest(listOf(theirDocument, own))
        )

        assertEquals(HttpStatusCode.OK, response.status)
        assertTheirsUntouched()
        assertNull(db.getDocumentWithContentById(own, mine))
    }

    @Test
    fun `saving documents skips the id of another workspace's and keeps the rest`() = testApplication {
        saveTheirDocument()
        val own = "doc_${UUID.randomUUID()}"

        val response = send(
            "/api/docs/workspace/document",
            SendDocumentsRequest(
                listOf(document(theirDocument, mine, "Taken", "step_a_$own"), document(own, mine, "Mine", "step_b_$own")),
                mine
            )
        )

        assertEquals(HttpStatusCode.OK, response.status)
        assertTheirsUntouched()
        assertEquals("Mine", db.getDocumentWithContentById(own, mine)?.title)
    }

    @Test
    fun `a deleted document of another workspace can't be taken either`() = testApplication {
        saveTheirDocument()
        send("/api/docs/workspace/$theirs/document/delete", DeleteDocumentsRequest(listOf(theirDocument)))

        send(
            "/api/docs/workspace/document",
            SendDocumentsRequest(listOf(document(theirDocument, mine, "Taken", "step_${UUID.randomUUID()}")), mine)
        )

        assertNull(db.getDocumentWithContentById(theirDocument, mine))
        assertTrue(theirDocument in db.documentEntityQueries.selectAllIdsByWorkspaceId(theirs).executeAsList())
    }

    @Test
    fun `upserting another workspace's document answers 404`() = testApplication {
        saveTheirDocument()

        val response = send(
            "/api/docs/workspace/$mine/document/upsert",
            UpsertDocumentRequest(document(theirDocument, mine, "Taken", "step_${UUID.randomUUID()}"))
        )

        assertEquals(HttpStatusCode.NotFound, response.status)
        assertTheirsUntouched()
    }

    @Test
    fun `a document can't carry another workspace's step, nor put one under it`() = testApplication {
        saveTheirDocument()
        val own = "doc_${UUID.randomUUID()}"
        val under = "step_${UUID.randomUUID()}"
        val document = document(own, mine, "Mine", theirStep, text = "Overwritten").copy(
            content = listOf(
                step(theirStep, "Overwritten"),
                step(under, "Injected", parentId = theirStep).copy(position = Rank.at(1)),
            )
        )

        send("/api/docs/workspace/document", SendDocumentsRequest(listOf(document), mine))

        assertTheirsUntouched()
        assertTrue(db.getDocumentWithContentById(own, mine)!!.content.isEmpty())
        assertNull(db.storyStepEntityQueries.selectById(under).executeAsOneOrNull())
    }

    @Test
    fun `syncing the steps of another workspace's document answers 404 and tells nothing`() = testApplication {
        saveTheirDocument()
        val change = StoryStepChangeApi(step(theirStep, "Overwritten"), Rank.at(0))

        val response = send("/api/docs/workspace/$mine/document/$theirDocument/steps/sync", sync(theirDocument, change))

        assertEquals(HttpStatusCode.NotFound, response.status)
        assertFalse("Secret" in response.bodyAsText())
        assertTheirsUntouched()
    }

    @Test
    fun `a step sync can't touch another workspace's step, and keeps its own`() = testApplication {
        saveTheirDocument()
        val own = "doc_${UUID.randomUUID()}"
        val under = "step_${UUID.randomUUID()}"
        val ownStep = "step_${UUID.randomUUID()}"

        val response = send(
            "/api/docs/workspace/$mine/document/$own/steps/sync",
            sync(
                own,
                StoryStepChangeApi(step(theirStep, "Overwritten"), Rank.at(0)),
                StoryStepChangeApi(step(under, "Injected", parentId = theirStep), Rank.at(1)),
                StoryStepChangeApi(step(ownStep, "Mine"), Rank.at(2)),
                deletions = listOf(theirStep),
            )
        )

        assertEquals(HttpStatusCode.OK, response.status)
        assertTrue(response.body<StoryStepSyncResponse>().updatedSteps.isEmpty())
        assertTheirsUntouched()
        assertNull(db.storyStepEntityQueries.selectById(under).executeAsOneOrNull())
        assertEquals(listOf(ownStep), db.getDocumentWithContentById(own, mine)!!.content.values.map { it.id })
    }

    @Test
    fun `describing a link card can't take another workspace's document nor ask the AI`() = testApplication {
        saveTheirDocument()
        val card = StoryStep(
            id = "step_${UUID.randomUUID()}",
            type = StoryTypes.LINK_CARD.type,
            url = "https://example.com"
        ).toApi(Rank.at(1))
        var asked = false

        val result = DocumentsService.describeLinkCard(
            documentId = theirDocument,
            workspaceId = mine,
            request = LinkCardDescriptionRequest(storyStep = card, position = Rank.at(1), requestTimestamp = 6_000L),
            describe = {
                asked = true
                "A description"
            },
            writeopiaDb = db
        )

        assertTrue(result is DocumentsService.LinkCardDescriptionResult.InvalidRequest)
        assertFalse(asked)
        assertTheirsUntouched()
    }

    @Test
    fun `saving folders skips another workspace's and the root`() = testApplication {
        application { module(db, debugMode = true) }
        val theirFolder = "folder_${UUID.randomUUID()}"
        val own = "folder_${UUID.randomUUID()}"
        fun folder(id: String, workspaceId: String, title: String) = FolderApi(
            id = id,
            title = title,
            parentId = "root",
            createdAt = Clock.System.now(),
            lastUpdatedAt = Clock.System.now(),
            workspaceId = workspaceId,
            itemCount = 0L,
        )
        send("/api/docs/workspace/folder", SendFoldersRequest(listOf(folder(theirFolder, theirs, "Theirs")), theirs))

        val response = send(
            "/api/docs/workspace/folder",
            SendFoldersRequest(
                listOf(folder(theirFolder, mine, "Taken"), folder("root", mine, "Root"), folder(own, mine, "Mine")),
                mine
            )
        )

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("Theirs", db.getFolderById(theirFolder, theirs)?.title)
        assertNull(db.getFolderById(theirFolder, mine))
        assertNull(db.getFolderById("root", mine))
        assertEquals("Mine", db.getFolderById(own, mine)?.title)
    }

    @Test
    fun `saving tags skips another workspace's and keeps the rest`() = testApplication {
        application { module(db, debugMode = true) }
        val theirTag = "tag_${UUID.randomUUID()}"
        val own = "tag_${UUID.randomUUID()}"
        fun tag(id: String, workspaceId: String, name: String) =
            DocumentTagApi(id = id, workspaceId = workspaceId, name = name, createdAt = 1L, lastUpdatedAt = 2L)
        send("/api/docs/workspace/tag", SendDocumentTagsRequest(listOf(tag(theirTag, theirs, "Theirs")), theirs))

        val response = send(
            "/api/docs/workspace/tag",
            SendDocumentTagsRequest(listOf(tag(theirTag, mine, "Taken"), tag(own, mine, "Mine")), mine)
        )

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(listOf("Theirs"), db.allDocumentTagsByWorkspaceId(theirs).map { it.name })
        assertEquals(listOf("Mine"), db.allDocumentTagsByWorkspaceId(mine).map { it.name })
    }
}
