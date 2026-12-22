@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.documents.webpresentation

import io.writeopia.api.documents.documents.configureTestPersistence
import io.writeopia.api.documents.webpresentation.generation.PageRenderer
import io.writeopia.api.documents.webpresentation.generation.PresentationContent
import io.writeopia.api.genai.model.AiGenerateResponse
import io.writeopia.backend.models.render.RenderRequest
import io.writeopia.backend.models.render.RenderResponse
import io.writeopia.backend.models.render.RenderShot
import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.serialization.response.WebPresentationJobStatus
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** Answers each kind of AI call from its own queue, and remembers the prompts. */
internal class ScriptedAi(
    plans: List<String> = listOf(PLAN),
    pages: List<String> = listOf(page("one")),
    reviews: List<String> = listOf(REVIEW_OK),
) : PresentationAi {
    private val plans = ArrayDeque(plans)
    private val pages = ArrayDeque(pages)
    private val reviews = ArrayDeque(reviews)
    val prompts = mutableListOf<String>()
    val reviewImages = mutableListOf<Int>()

    override suspend fun text(prompt: String, json: Boolean, thinkingBudget: Int?, maxOutputTokens: Int?): AiGenerateResponse {
        prompts += prompt
        val queue = if (prompt.startsWith("You plan")) plans else pages
        return AiGenerateResponse(response = queue.removeFirstOrNull() ?: "nothing", done = true)
    }

    override suspend fun withImages(prompt: String, pngs: List<ByteArray>): AiGenerateResponse {
        prompts += prompt
        reviewImages += pngs.size
        return AiGenerateResponse(response = reviews.removeFirstOrNull() ?: REVIEW_OK, done = true)
    }

    val plannerCalls get() = prompts.count { it.startsWith("You plan") }
    val writerCalls get() = prompts.count { it.startsWith("You write") }
    val repairCalls get() = prompts.count { it.startsWith("The presentation page below") }
    val reviewCalls get() = reviewImages.size

    companion object {
        const val PLAN = """{"kind":"brief","title":"How to start a club","language":"en","concept":"cards on a table",
            "layout":"all cards first","navigation":"camera flies","style":"dark",
            "items":[{"heading":"One","body":["a"]},{"heading":"Two","body":["b"]},{"heading":"Three","body":["c"]}]}"""
        const val REVIEW_OK = """{"ok": true, "score": 8, "problems": []}"""

        /** A page that keeps its texts in the content block, with [marker] to tell pages apart. */
        fun page(marker: String) =
            "```html\n<!doctype html><html><head>" +
                "<script type=\"application/json\" id=\"writeopia-content\">" +
                "{\"slides\":[{\"id\":\"s1\",\"fields\":[{\"key\":\"title\",\"text\":\"Start a club\"}]}]}</script>\n" +
                PresentationContent.BINDING_SCRIPT +
                "</head><body><p>$marker</p><h2 data-wr=\"s1.title\"></h2>" +
                "<script>window.writeopiaDeck = {count: 3, current: () => 0, go: (i) => {}};</script></body></html>\n```"
    }
}

/** Renders every page the same way, or as [byMarker] says for the page holding a marker. */
internal class FakeRenderer(private val byMarker: Map<String, RenderResponse> = emptyMap()) : PageRenderer {
    val rendered = mutableListOf<RenderRequest>()

    override suspend fun render(request: RenderRequest): RenderResponse {
        rendered += request
        return byMarker.entries.firstOrNull { (marker, _) -> request.html.contains("<p>$marker</p>") }?.value ?: GOOD
    }

    companion object {
        private fun shot(step: Int, changed: Boolean = true, visible: Boolean = true) = RenderShot(step, "AA==", changed, visible)

        val GOOD = RenderResponse(contract = true, count = 3, shots = listOf(shot(-1), shot(0), shot(1), shot(2)))
        val SCRIPT_ERROR = GOOD.copy(errors = listOf("TypeError: x is undefined"))
        val STUCK = GOOD.copy(shots = listOf(shot(-1), shot(0), shot(1, changed = false), shot(2, changed = false)))
        val BLANK = GOOD.copy(shots = listOf(shot(-1, visible = false), shot(0), shot(1), shot(2)))
        val TEXT_NOT_DRAWN = GOOD.copy(boundTexts = mapOf("s1.title" to ""))
    }
}

class WebPresentationGeneratorTest {

    private val db = configureTestPersistence()
    private val storage = DebugWebPresentationStorage()
    private val service = WebPresentationsService(db, storage, isWorkspaceClosed = { false })
    private val workspaceId = "ws-generate-${UUID.randomUUID()}"

    private fun document(text: String = "Create a presentation with cards and a camera", parentId: String = "folder-1") = Document(
        id = "doc-1",
        title = "Presentation - Club",
        content = mapOf(
            "0001000000" to StoryStep(type = StoryTypes.TITLE.type, text = "Presentation - Club"),
            "0002000000" to StoryStep(type = StoryTypes.TEXT.type, text = text),
        ),
        createdAt = Instant.fromEpochMilliseconds(0),
        lastUpdatedAt = Instant.fromEpochMilliseconds(0),
        lastSyncedAt = null,
        workspaceId = workspaceId,
        parentId = parentId,
    )

    private fun generator(
        ai: ScriptedAi,
        renderer: PageRenderer? = FakeRenderer(),
        document: Document? = document(),
        now: () -> Long = { 0L },
    ) = WebPresentationGenerator(
        service = service,
        document = { _, _ -> document },
        ai = ai,
        renderer = renderer,
        now = now,
    )

    @AfterTest
    fun tearDown() {
        db.webPresentationsOfWorkspace(workspaceId).forEach { db.deleteWebPresentation(it.id, workspaceId) }
    }

    @Test
    fun `a good page is planned, written, checked, reviewed and published in the folder of the document`() = runTest {
        val ai = ScriptedAi()
        val renderer = FakeRenderer()
        val stages = mutableListOf<String>()

        val result = generator(ai, renderer).generate(workspaceId, "doc-1", "user-1", folderId = null) { stages += it }

        val presentation = assertIs<WebPresentationGenerator.Result.Published>(result).presentation
        assertEquals("How to start a club", presentation.title)
        assertEquals("folder-1", presentation.folderId)
        assertEquals(
            listOf(
                WebPresentationJobStatus.PLANNING,
                WebPresentationJobStatus.WRITING,
                WebPresentationJobStatus.CHECKING,
                WebPresentationJobStatus.PUBLISHING,
            ),
            stages
        )
        assertEquals(listOf(1, 1, 0, 1), listOf(ai.plannerCalls, ai.writerCalls, ai.repairCalls, ai.reviewCalls))
        // The page is published as the writer wrote it, without the code fence.
        val page = storage.read(workspaceId, presentation.id)!!.decodeToString()
        assertTrue(page.startsWith("<!doctype html>") && page.endsWith("</html>"))
        // The steps of the plan are rendered, and the reviewer sees the opening view and three steps.
        assertEquals(3, renderer.rendered.single().steps)
        assertEquals(listOf(4), ai.reviewImages)
        // The brief's requests are put first for the writer.
        assertTrue(ai.prompts.first { it.startsWith("You write") }.contains("their requests win"))
    }

    @Test
    fun `a brief from the presentation assistant is planned as a brief and published with no document`() = runTest {
        // The planner calls it content: a brief from the assistant is a brief all the same.
        val ai = ScriptedAi(plans = listOf(ScriptedAi.PLAN.replace("\"kind\":\"brief\"", "\"kind\":\"content\"")))

        val result = generator(ai, document = null).generateFromBrief(
            workspaceId,
            "user-1",
            title = "Club",
            brief = "Five slides about starting a chess club, for students, dark and playful.",
            folderId = "folder-9",
        )

        val presentation = assertIs<WebPresentationGenerator.Result.Published>(result).presentation
        assertEquals("", presentation.documentId)
        assertEquals("folder-9", presentation.folderId)
        val planner = ai.prompts.first { it.startsWith("You plan") }
        assertTrue(planner.contains("presentation assistant") && planner.contains("starting a chess club"))
        assertTrue(ai.prompts.first { it.startsWith("You write") }.contains("their requests win"))
    }

    @Test
    fun `a brief with no folder goes to the top level`() = runTest {
        val result = generator(ScriptedAi(), document = null)
            .generateFromBrief(workspaceId, "user-1", title = "Club", brief = "A deck about clubs", folderId = null)

        assertEquals(
            WebPresentationsService.ROOT_FOLDER,
            assertIs<WebPresentationGenerator.Result.Published>(result).presentation.folderId
        )
    }

    @Test
    fun `an empty brief is refused`() = runTest {
        val result = generator(ScriptedAi(), document = null)
            .generateFromBrief(workspaceId, "user-1", title = "Club", brief = "  ", folderId = null)

        assertIs<WebPresentationGenerator.Result.Invalid>(result)
    }

    @Test
    fun `a page with script errors is repaired and the repaired page is published`() = runTest {
        val ai = ScriptedAi(pages = listOf(ScriptedAi.page("broken"), ScriptedAi.page("fixed")))
        val renderer = FakeRenderer(mapOf("broken" to FakeRenderer.SCRIPT_ERROR))
        val stages = mutableListOf<String>()

        val result = generator(ai, renderer).generate(workspaceId, "doc-1", "user-1", null) { stages += it }

        val presentation = assertIs<WebPresentationGenerator.Result.Published>(result).presentation
        assertTrue(storage.read(workspaceId, presentation.id)!!.decodeToString().contains("<p>fixed</p>"))
        assertTrue(WebPresentationJobStatus.FIXING in stages)
        val repair = ai.prompts.single { it.startsWith("The presentation page below") }
        assertTrue(repair.contains("TypeError: x is undefined") && repair.contains("<p>broken</p>"))
        // The broken page wasn't reviewed: hard problems skip the reviewer.
        assertEquals(1, ai.reviewCalls)
    }

    @Test
    fun `the reviewer's problems are repaired, and a page that never pleases it is still published`() = runTest {
        val notOk = """{"ok": false, "score": 4, "problems": ["The text of card 2 is cut off"]}"""
        val ai = ScriptedAi(
            pages = listOf(ScriptedAi.page("a"), ScriptedAi.page("b"), ScriptedAi.page("c")),
            reviews = listOf(notOk, """{"ok": false, "score": 6, "problems": ["low contrast"]}""", notOk),
        )

        val result = generator(ai).generate(workspaceId, "doc-1", "user-1", null)

        val presentation = assertIs<WebPresentationGenerator.Result.Published>(result).presentation
        assertEquals(2, ai.repairCalls)
        assertTrue(ai.prompts.first { it.startsWith("The presentation page below") }.contains("The text of card 2 is cut off"))
        // The best review wins: the second page.
        assertTrue(storage.read(workspaceId, presentation.id)!!.decodeToString().contains("<p>b</p>"))
    }

    @Test
    fun `nothing is published when every page stays broken`() = runTest {
        val ai = ScriptedAi(pages = listOf(ScriptedAi.page("x"), ScriptedAi.page("y"), ScriptedAi.page("z")))
        val renderer = FakeRenderer(mapOf("x" to FakeRenderer.STUCK, "y" to FakeRenderer.BLANK, "z" to FakeRenderer.SCRIPT_ERROR))

        val result = generator(ai, renderer).generate(workspaceId, "doc-1", "user-1", null)

        val error = assertIs<WebPresentationGenerator.Result.Error>(result)
        assertEquals("The AI could not make a presentation that works. Please try again.", error.message)
        assertTrue(error.detail.contains("Script errors"))
        assertEquals(2, ai.repairCalls)
        assertTrue(db.webPresentationsOfWorkspace(workspaceId).isEmpty())
    }

    @Test
    fun `a page that doesn't draw its texts from the content block is repaired`() = runTest {
        val ai = ScriptedAi(pages = listOf(ScriptedAi.page("unbound"), ScriptedAi.page("bound")))
        val renderer = FakeRenderer(mapOf("unbound" to FakeRenderer.TEXT_NOT_DRAWN))

        assertIs<WebPresentationGenerator.Result.Published>(generator(ai, renderer).generate(workspaceId, "doc-1", "user-1", null))

        assertTrue(ai.prompts.single { it.startsWith("The presentation page below") }.contains("s1.title"))
    }

    @Test
    fun `the writer is told to keep every text in the content block`() = runTest {
        val ai = ScriptedAi()
        generator(ai).generate(workspaceId, "doc-1", "user-1", null)

        val writer = ai.prompts.first { it.startsWith("You write") }
        assertTrue(writer.contains("id=\"writeopia-content\"") && writer.contains("data-wr=\"s1.title\"") && writer.contains("window.writeopiaText"))
    }

    @Test
    fun `a page missing the navigation is refused before rendering`() = runTest {
        val noContract = "<!doctype html><html><body><p>plain</p></body></html>"
        val ai = ScriptedAi(pages = listOf(noContract, ScriptedAi.page("ok")))
        val renderer = FakeRenderer()

        assertIs<WebPresentationGenerator.Result.Published>(generator(ai, renderer).generate(workspaceId, "doc-1", "user-1", null))

        assertTrue(ai.prompts.single { it.startsWith("The presentation page below") }.contains("window.writeopiaDeck is missing"))
        assertEquals(1, renderer.rendered.size)
    }

    @Test
    fun `without a renderer the page is only checked statically and not reviewed`() = runTest {
        val ai = ScriptedAi()

        assertIs<WebPresentationGenerator.Result.Published>(generator(ai, renderer = null).generate(workspaceId, "doc-1", "user-1", null))
        assertEquals(0, ai.reviewCalls)
    }

    @Test
    fun `a renderer that is down doesn't stop the presentation`() = runTest {
        val ai = ScriptedAi()
        val down = PageRenderer { throw IllegalStateException("503") }

        assertIs<WebPresentationGenerator.Result.Published>(generator(ai, down).generate(workspaceId, "doc-1", "user-1", null))
    }

    @Test
    fun `an unusable plan is asked again once, then the presentation fails`() = runTest {
        val retried = ScriptedAi(plans = listOf("Sure! Here is a plan.", ScriptedAi.PLAN))
        assertIs<WebPresentationGenerator.Result.Published>(generator(retried).generate(workspaceId, "doc-1", "user-1", null))
        assertEquals(2, retried.plannerCalls)

        val failing = ScriptedAi(plans = listOf("no", """{"items": []}"""))
        assertIs<WebPresentationGenerator.Result.Error>(generator(failing).generate(workspaceId, "doc-1", "user-1", null))
        assertEquals(0, failing.writerCalls)
    }

    @Test
    fun `no repair starts after the deadline`() = runTest {
        var time = 0L
        val ai = ScriptedAi(pages = listOf(ScriptedAi.page("broken"), ScriptedAi.page("fixed")))
        val renderer = PageRenderer { request ->
            // Rendering takes the whole budget.
            time += 300_000
            if (request.html.contains("<p>broken</p>")) FakeRenderer.SCRIPT_ERROR else FakeRenderer.GOOD
        }

        val result = generator(ai, renderer, now = { time }).generate(workspaceId, "doc-1", "user-1", null)

        assertIs<WebPresentationGenerator.Result.Error>(result)
        assertEquals(0, ai.repairCalls)
    }

    @Test
    fun `a folder asked for wins over the folder of the document`() = runTest {
        val result = generator(ScriptedAi()).generate(workspaceId, "doc-1", "user-1", folderId = "talks")

        assertEquals("talks", assertIs<WebPresentationGenerator.Result.Published>(result).presentation.folderId)
    }

    @Test
    fun `a document not on the server is not found and an empty one is refused`() = runTest {
        val missing = ScriptedAi()
        assertIs<WebPresentationGenerator.Result.NotFound>(generator(missing, document = null).generate(workspaceId, "doc-1", "user-1", null))
        assertTrue(missing.prompts.isEmpty())

        val empty = Document(
            id = "doc-1",
            createdAt = Instant.fromEpochMilliseconds(0),
            lastUpdatedAt = Instant.fromEpochMilliseconds(0),
            lastSyncedAt = null,
            workspaceId = workspaceId,
            parentId = "root",
        )
        assertIs<WebPresentationGenerator.Result.Invalid>(generator(ScriptedAi(), document = empty).generate(workspaceId, "doc-1", "user-1", null))
    }
}
