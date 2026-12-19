@file:OptIn(ExperimentalTime::class)

package io.writeopia.notemenu.viewmodel

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import io.writeopia.LocalAiRepository
import io.writeopia.ai.AiClients
import io.writeopia.ai.ResolvedAi
import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.core.folders.api.DocumentsApi
import io.writeopia.core.folders.repository.folder.NotesUseCase
import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.models.document.Folder
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.models.story.Tag
import io.writeopia.sdk.utils.iterables.Rank
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

class DocumentsIndexerTest {

    private val notesUseCase: NotesUseCase = mockk(relaxed = true)
    private val authRepository: AuthRepository = mockk()
    private val documentsApi: DocumentsApi = mockk(relaxed = true)
    private val localAiRepository: LocalAiRepository = mockk()
    private val aiClients: AiClients = mockk()

    private val userId = "user"
    private val workspaceId = "workspace"

    private fun document(id: String, title: String, text: String = "") = Document(
        id = id,
        title = title,
        content = mapOf(
            Rank.at(0) to StoryStep(type = StoryTypes.TITLE.type, text = title),
            Rank.at(1) to StoryStep(type = StoryTypes.TEXT.type, text = text),
        ),
        createdAt = Clock.System.now(),
        lastUpdatedAt = Clock.System.now(),
        lastSyncedAt = null,
        workspaceId = workspaceId,
        parentId = "folder"
    )

    private fun folder() = Folder(
        id = "folder",
        parentId = Folder.ROOT_PATH,
        title = "Recipes",
        createdAt = Clock.System.now(),
        lastUpdatedAt = Clock.System.now(),
        workspaceId = workspaceId,
        itemCount = 0,
    )

    private fun indexer() = DocumentsIndexer(notesUseCase, authRepository, documentsApi, aiClients)

    private fun steps(document: Document) = document.content.toSortedMap().values.toList()

    private fun entries(vararg titles: String) =
        titles.mapIndexed { i, title -> IndexEntry(id = "id$i", title = title, excerpt = "") }

    @Test
    fun `the AI groups the documents and every document gets one card`() = runTest {
        val documents = listOf(document("a", "Pasta"), document("b", "Cake"), document("c", "Soup"))
        coEvery { notesUseCase.getFolderById("folder") } returns folder()
        coEvery { notesUseCase.loadDocumentsInFolder("folder", workspaceId) } returns documents
        coEvery { aiClients.resolve(userId) } returns
            ResolvedAi.Local(localAiRepository, "http://localhost:11434", "llama3")
        coEvery { localAiRepository.generateReply(any(), any(), any()) } returns
            """
            ```json
            {"title": "Recipes index", "intro": "Dishes.",
             "sections": [
               {"heading": "Mains", "documents": [
                 {"number": 1, "description": "Fresh pasta with tomato."},
                 {"number": "3", "description": "A winter soup."}]},
               {"heading": "Desserts", "documents": [2]}]}
            ```
            """.trimIndent()
        coEvery { authRepository.isLoggedIn() } returns false

        val saved = slot<Document>()
        coEvery { notesUseCase.saveDocumentDb(capture(saved)) } returns Unit

        val result = indexer().indexFolder("folder", workspaceId, userId)

        assertTrue(result.isSuccess)
        val index = saved.captured
        assertEquals("folder", index.parentId)
        assertEquals("Recipes index", index.title)

        val steps = steps(index)
        assertEquals(StoryTypes.TITLE.type, steps[0].type)
        assertEquals("Dishes.", steps[1].text)
        assertEquals("Mains", steps[2].text)
        assertTrue(steps[2].tags.any { it.tag == Tag.H2 })
        // Each card is followed by what the AI wrote about it, as a paragraph.
        assertEquals("a", steps[3].documentLink?.id)
        assertEquals(StoryTypes.TEXT.type, steps[4].type)
        assertEquals("Fresh pasta with tomato.", steps[4].text)
        assertEquals("c", steps[5].documentLink?.id)
        assertEquals("A winter soup.", steps[6].text)
        assertEquals("Desserts", steps[7].text)
        // A document given by its number alone has its card and no paragraph.
        assertEquals("b", steps[8].documentLink?.id)
        assertEquals("Cake", steps[8].text)
        assertEquals(9, steps.size)
        assertTrue(steps.filter { it.documentLink != null }.all { it.type == StoryTypes.DOCUMENT_CARD.type })
    }

    @Test
    fun `without an AI the index lists every document by title`() = runTest {
        val documents = listOf(document("b", "beta"), document("a", "Alpha"))
        coEvery { notesUseCase.loadDocumentsByIds(listOf("b", "a"), workspaceId) } returns documents
        coEvery { aiClients.resolve(userId) } returns null
        coEvery { authRepository.isLoggedIn() } returns false

        val saved = slot<Document>()
        coEvery { notesUseCase.saveDocumentDb(capture(saved)) } returns Unit

        val result = indexer().indexDocuments(listOf("b", "a"), "target", workspaceId, userId)

        assertTrue(result.isSuccess)
        val steps = steps(saved.captured)
        assertEquals("Index", saved.captured.title)
        assertEquals("target", saved.captured.parentId)
        assertEquals(listOf("a", "b"), steps.drop(1).map { it.documentLink?.id })
    }

    @Test
    fun `an unreadable AI answer still writes the plain index`() = runTest {
        coEvery { notesUseCase.loadDocumentsByIds(any(), workspaceId) } returns listOf(document("a", "A"))
        coEvery { aiClients.resolve(userId) } returns
            ResolvedAi.Local(localAiRepository, "http://localhost:11434", "llama3")
        coEvery { localAiRepository.generateReply(any(), any(), any()) } returns "Sure! Here it is."
        coEvery { authRepository.isLoggedIn() } returns false

        val result = indexer().indexDocuments(listOf("a"), "target", workspaceId, userId)

        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { notesUseCase.saveDocumentDb(any()) }
    }

    @Test
    fun `an empty folder writes nothing`() = runTest {
        coEvery { notesUseCase.getFolderById("folder") } returns folder()
        coEvery { notesUseCase.loadDocumentsInFolder("folder", workspaceId) } returns emptyList()

        val result = indexer().indexFolder("folder", workspaceId, userId)

        assertTrue(result.isFailure)
        coVerify(exactly = 0) { notesUseCase.saveDocumentDb(any()) }
    }

    @Test
    fun `parse drops unknown and repeated numbers and keeps forgotten documents`() {
        val plan = IndexPlan.parse(
            """{"sections": [{"heading": "One", "documents": [1, 1, 9]}, {"heading": "Empty", "documents": []}]}""",
            count = 3
        )!!

        assertEquals(
            listOf(IndexPlan.Section("One", listOf(0)), IndexPlan.Section("Other documents", listOf(1, 2))),
            plan.sections
        )
        assertNull(plan.title)
    }

    @Test
    fun `parse refuses an answer without sections`() {
        assertNull(IndexPlan.parse("""{"title": "x", "sections": []}""", count = 2))
        assertNull(IndexPlan.parse("no json here", count = 2))
    }

    @Test
    fun `the prompt numbers the documents from one`() {
        val prompt = IndexPrompt.build(entries("First", "Second"), folderTitle = "Work")

        assertTrue(prompt.contains("1. First"))
        assertTrue(prompt.contains("2. Second"))
        assertTrue(prompt.contains("\"Work\""))
    }
}
