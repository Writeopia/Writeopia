@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.documents.webpresentation

import io.writeopia.api.documents.documents.configureTestPersistence
import io.writeopia.api.genai.model.AiGenerateResponse
import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

class WebPresentationGeneratorTest {

    private val db = configureTestPersistence()
    private val storage = DebugWebPresentationStorage()
    private val service = WebPresentationsService(db, storage, isWorkspaceClosed = { false })
    private val workspaceId = "ws-generate-${UUID.randomUUID()}"

    private val slides = """
        <style>:root { --accent: #c33; }</style>
        <section class="slide"><h1>Roadmap</h1></section>
        <section class="slide"><h2>Goals</h2></section>
    """.trimIndent()

    private fun document(text: String = "Ship the editor", parentId: String = "folder-1") = Document(
        id = "doc-1",
        title = "Roadmap",
        content = mapOf(
            "0001000000" to StoryStep(type = StoryTypes.TITLE.type, text = "Roadmap"),
            "0002000000" to StoryStep(type = StoryTypes.TEXT.type, text = text),
        ),
        createdAt = Instant.fromEpochMilliseconds(0),
        lastUpdatedAt = Instant.fromEpochMilliseconds(0),
        lastSyncedAt = null,
        workspaceId = workspaceId,
        parentId = parentId,
    )

    private fun generator(document: Document?, vararg answers: AiGenerateResponse): Pair<WebPresentationGenerator, MutableList<String>> {
        val prompts = mutableListOf<String>()
        val queue = ArrayDeque(answers.toList())
        val generator = WebPresentationGenerator(
            service = service,
            document = { _, _ -> document },
            generate = { prompt, _ -> prompts += prompt; queue.removeFirst() },
        )
        return generator to prompts
    }

    @AfterTest
    fun tearDown() {
        db.webPresentationsOfWorkspace(workspaceId).forEach { db.deleteWebPresentation(it.id, workspaceId) }
    }

    @Test
    fun `publishes the deck in the folder of the document`() = runTest {
        val (generator, prompts) = generator(document(), AiGenerateResponse(response = slides, done = true))

        val result = generator.generate(workspaceId, "doc-1", "user-1", folderId = null, model = null)

        val presentation = assertIs<WebPresentationGenerator.Result.Published>(result).presentation
        assertEquals("Roadmap", presentation.title)
        assertEquals("folder-1", presentation.folderId)
        assertTrue(prompts.single().contains("Ship the editor"))
        val page = storage.page(presentation.id)!!.decodeToString()
        assertTrue(page.contains("<h2>Goals</h2>"))
        assertEquals(listOf(presentation.id), db.webPresentationsOf(workspaceId, "doc-1").map { it.id })
    }

    @Test
    fun `a folder asked for wins over the folder of the document`() = runTest {
        val (generator, _) = generator(document(), AiGenerateResponse(response = slides, done = true))

        val result = generator.generate(workspaceId, "doc-1", "user-1", folderId = "talks", model = null)

        assertEquals("talks", assertIs<WebPresentationGenerator.Result.Published>(result).presentation.folderId)
    }

    @Test
    fun `an answer without slides is asked again once`() = runTest {
        val (generator, prompts) = generator(
            document(),
            AiGenerateResponse(response = "Sure! Here are the slides.", done = true),
            AiGenerateResponse(response = slides, done = true),
        )

        assertIs<WebPresentationGenerator.Result.Published>(generator.generate(workspaceId, "doc-1", "user-1", null, null))
        assertEquals(2, prompts.size)
    }

    @Test
    fun `nothing is published when the AI fails`() = runTest {
        val (generator, _) = generator(
            document(),
            AiGenerateResponse(error = "quota"),
            AiGenerateResponse(response = "no slides", done = true),
        )

        assertIs<WebPresentationGenerator.Result.Error>(generator.generate(workspaceId, "doc-1", "user-1", null, null))
        assertTrue(db.webPresentationsOfWorkspace(workspaceId).isEmpty())
    }

    @Test
    fun `a document not on the server is not found and an empty one is refused`() = runTest {
        val (missing, missingPrompts) = generator(null)
        assertIs<WebPresentationGenerator.Result.NotFound>(missing.generate(workspaceId, "doc-1", "user-1", null, null))
        assertTrue(missingPrompts.isEmpty())

        val empty = Document(
            id = "doc-1",
            createdAt = Instant.fromEpochMilliseconds(0),
            lastUpdatedAt = Instant.fromEpochMilliseconds(0),
            lastSyncedAt = null,
            workspaceId = workspaceId,
            parentId = "root",
        )
        val (blank, _) = generator(empty)
        assertIs<WebPresentationGenerator.Result.Invalid>(blank.generate(workspaceId, "doc-1", "user-1", null, null))
    }
}
