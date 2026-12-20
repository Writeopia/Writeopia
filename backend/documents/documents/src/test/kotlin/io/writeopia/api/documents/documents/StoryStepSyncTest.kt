@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.documents.documents

import io.writeopia.sdk.utils.iterables.Rank
import io.writeopia.api.documents.documents.repository.getDocumentById
import io.writeopia.api.documents.documents.repository.getDocumentWithContentById
import io.writeopia.api.documents.documents.repository.getStoryStepsAfterTime
import io.writeopia.api.documents.documents.repository.saveDocument
import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.serialization.data.DocumentApi
import io.writeopia.sdk.serialization.extensions.toApi
import io.writeopia.sdk.serialization.request.StoryStepChangeApi
import io.writeopia.sdk.serialization.request.StoryStepSyncRequest
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

class StoryStepSyncTest {

    private val db = configureTestPersistence()
    private val workspaceId = "workspace-step-sync"
    private val documentId = "doc-step-sync"

    /** A document edited on a client at [editedAt], epoch milliseconds. */
    private val editedAt = 1_791_998_156_814L

    private fun request(step: StoryStep, requestTimestamp: Long, lastSync: Long = 0L) =
        StoryStepSyncRequest(
            documentId = documentId,
            workspaceId = workspaceId,
            lastSyncTimestamp = lastSync,
            requestTimestamp = requestTimestamp,
            changes = listOf(StoryStepChangeApi(storyStep = step.toApi(Rank.at(1)), position = Rank.at(1))),
            deletions = emptyList()
        )

    private fun storeDocument(lastUpdatedAt: Long, lastSyncedAt: Long) {
        db.saveDocument(
            Document(
                id = documentId,
                title = "Plan",
                createdAt = Instant.fromEpochMilliseconds(lastUpdatedAt),
                lastUpdatedAt = Instant.fromEpochMilliseconds(lastUpdatedAt),
                lastSyncedAt = Instant.fromEpochMilliseconds(lastSyncedAt),
                workspaceId = workspaceId,
                parentId = "root",
                content = mapOf(Rank.at(0) to StoryStep(id = "title", type = StoryTypes.TITLE.type, text = "Plan"))
            )
        )
    }

    @AfterTest
    fun tearDown() {
        db.storyStepEntityQueries.deleteByDocumentId(documentId)
        db.documentEntityQueries.hardDeleteByWorkspaceId(workspaceId)
    }

    @Test
    fun `a step sync marks the document row as changed and synced`() = runBlocking {
        storeDocument(lastUpdatedAt = editedAt - 60_000, lastSyncedAt = editedAt - 60_000)
        val before = System.currentTimeMillis()

        DocumentsService.syncStorySteps(
            documentId = documentId,
            workspaceId = workspaceId,
            request = request(StoryStep(id = "line", type = StoryTypes.TEXT.type, text = "New line"), editedAt),
            writeopiaDb = db
        )

        val document = db.getDocumentById(documentId, workspaceId)!!
        assertEquals(editedAt, document.lastUpdatedAt.toEpochMilliseconds())
        // Server time: a folder diff from before this sync now lists the document.
        assertTrue(document.lastSyncedAt!!.toEpochMilliseconds() >= before)
    }

    @Test
    fun `the depth of a synced step is stored and read back`() = runBlocking {
        storeDocument(lastUpdatedAt = editedAt - 60_000, lastSyncedAt = editedAt - 60_000)

        DocumentsService.syncStorySteps(
            documentId = documentId,
            workspaceId = workspaceId,
            request = request(
                StoryStep(id = "line", type = StoryTypes.UNORDERED_LIST_ITEM.type, text = "Sub item", depth = 2),
                editedAt
            ),
            writeopiaDb = db
        )

        val steps = db.getDocumentWithContentById(documentId, workspaceId)!!.content.values
        assertEquals(2, steps.single { it.id == "line" }.depth)
        assertEquals(0, steps.single { it.id == "title" }.depth)
    }

    @Test
    fun `a step sync never moves the document back in time`() = runBlocking {
        storeDocument(lastUpdatedAt = editedAt + 5_000, lastSyncedAt = editedAt)

        DocumentsService.syncStorySteps(
            documentId = documentId,
            workspaceId = workspaceId,
            request = request(StoryStep(id = "line", type = StoryTypes.TEXT.type, text = "Older"), editedAt),
            writeopiaDb = db
        )

        assertEquals(editedAt + 5_000, db.getDocumentById(documentId, workspaceId)!!.lastUpdatedAt.toEpochMilliseconds())
    }

    @Test
    fun `a sync without changes leaves the document row alone`() = runBlocking {
        storeDocument(lastUpdatedAt = editedAt, lastSyncedAt = editedAt)

        DocumentsService.syncStorySteps(
            documentId = documentId,
            workspaceId = workspaceId,
            request = request(StoryStep(id = "line", type = StoryTypes.TEXT.type), editedAt).copy(changes = emptyList()),
            writeopiaDb = db
        )

        assertEquals(editedAt, db.getDocumentById(documentId, workspaceId)!!.lastSyncedAt!!.toEpochMilliseconds())
    }

    @Test
    fun `step timestamps keep their 64 bits`() = runBlocking {
        storeDocument(lastUpdatedAt = editedAt, lastSyncedAt = editedAt)

        DocumentsService.syncStorySteps(
            documentId = documentId,
            workspaceId = workspaceId,
            request = request(StoryStep(id = "line", type = StoryTypes.TEXT.type, text = "Line"), editedAt),
            writeopiaDb = db
        )

        val steps = db.getStoryStepsAfterTime(documentId, editedAt - 1)
        assertEquals(listOf("line"), steps.map { (_, step) -> step.id })
        assertEquals(editedAt, steps.single().second.lastUpdatedAt)
        assertTrue(db.getStoryStepsAfterTime(documentId, editedAt).isEmpty())
    }

    @Test
    fun `steps that arrive before their document make it in the folder the request names`() = runBlocking {
        val metadata = DocumentApi(
            id = documentId,
            title = "Notes",
            workspaceId = workspaceId,
            createdAt = editedAt - 1_000,
            parentId = "writeopiaFolder",
            isLocked = true,
        )

        DocumentsService.syncStorySteps(
            documentId = documentId,
            workspaceId = workspaceId,
            request = request(StoryStep(id = "line", type = StoryTypes.TEXT.type, text = "Hello"), editedAt)
                .copy(document = metadata),
            writeopiaDb = db
        )

        val document = db.getDocumentById(documentId, workspaceId)!!
        assertEquals("writeopiaFolder", document.parentId)
        assertEquals("Notes", document.title)
        assertEquals(editedAt - 1_000, document.createdAt.toEpochMilliseconds())
        assertTrue(document.isLocked)
    }

    @Test
    fun `steps from an older client, without the document, make it at the top level`() = runBlocking {
        DocumentsService.syncStorySteps(
            documentId = documentId,
            workspaceId = workspaceId,
            request = request(StoryStep(id = "line", type = StoryTypes.TEXT.type, text = "Hello"), editedAt),
            writeopiaDb = db
        )

        val document = db.getDocumentById(documentId, workspaceId)!!
        assertEquals("root", document.parentId)
        assertEquals("Untitled", document.title)
    }

    @Test
    fun `the document of a step sync never changes a document the backend has`() = runBlocking {
        storeDocument(lastUpdatedAt = editedAt - 60_000, lastSyncedAt = editedAt - 60_000)

        DocumentsService.syncStorySteps(
            documentId = documentId,
            workspaceId = workspaceId,
            request = request(StoryStep(id = "line", type = StoryTypes.TEXT.type, text = "Hello"), editedAt)
                .copy(document = DocumentApi(id = documentId, title = "Stale", workspaceId = workspaceId, parentId = "elsewhere")),
            writeopiaDb = db
        )

        val document = db.getDocumentById(documentId, workspaceId)!!
        assertEquals("root", document.parentId)
        assertEquals("Plan", document.title)
    }
}
