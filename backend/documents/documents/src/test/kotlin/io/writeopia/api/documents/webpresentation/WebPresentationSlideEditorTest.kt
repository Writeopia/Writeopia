package io.writeopia.api.documents.webpresentation

import io.writeopia.api.documents.documents.configureTestPersistence
import io.writeopia.api.documents.webpresentation.generation.PageRenderer
import io.writeopia.api.documents.webpresentation.generation.PresentationContent
import io.writeopia.sdk.serialization.data.WebPresentationFieldApi
import io.writeopia.sdk.serialization.request.EditedSlideApi
import io.writeopia.backend.models.render.RenderRequest
import io.writeopia.backend.models.render.RenderResponse
import io.writeopia.backend.models.render.RenderShot
import io.writeopia.sdk.serialization.response.WebPresentationJobStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Renders a page as its `count:` says: the opening view, then the steps asked for. */
internal class CountingRenderer : PageRenderer {
    val rendered = mutableListOf<RenderRequest>()

    override suspend fun render(request: RenderRequest): RenderResponse {
        rendered += request
        val count = Regex("count: (\\d+)").find(request.html)!!.groupValues[1].toInt()
        val steps = (request.from until minOf(request.from + request.steps, count)).map { RenderShot(it, "AA==", true, true) }
        return RenderResponse(contract = true, count = count, shots = listOf(RenderShot(-1, "AA==", true, true)) + steps)
    }
}

class WebPresentationSlideEditorTest {

    private val db = configureTestPersistence()
    private val storage = DebugWebPresentationStorage()
    private val service = WebPresentationsService(db, storage, isWorkspaceClosed = { false })
    private val workspaceId = "ws-slides-${UUID.randomUUID()}"

    /** A deck whose slides are [slides] (id to title), with [count] items. */
    private fun deck(vararg slides: Pair<String, String>, count: Int = slides.size) =
        "<!doctype html><html><head>" +
            "<script type=\"application/json\" id=\"writeopia-content\">{\"slides\":[" +
            slides.joinToString(",") { (id, title) -> "{\"id\":\"$id\",\"fields\":[{\"key\":\"title\",\"text\":\"$title\"}]}" } +
            "]}</script>\n" + PresentationContent.BINDING_SCRIPT +
            "</head><body>" + slides.joinToString("") { (id, _) -> "<section><h2 data-wr=\"$id.title\"></h2></section>" } +
            "<script>window.writeopiaDeck = {count: $count, current: () => 0, go: (i) => {}};</script></body></html>"

    private val original = deck("s1" to "Fight club", "s2" to "Rules", "s3" to "Thanks")

    private suspend fun published(html: String = original): WebPresentationRow {
        val result = service.publish(workspaceId, "doc-1", "user-1", "Club", html, presentationId = null)
        return assertIs<WebPresentationsService.Result.Published>(result).presentation
    }

    private fun editor(ai: ScriptedAi, renderer: PageRenderer? = CountingRenderer(), onDocument: suspend () -> Unit = {}) =
        WebPresentationSlideEditor(
            db = db,
            storage = storage,
            service = service,
            document = { _, _ -> onDocument(); null },
            ai = ai,
            renderer = renderer,
            now = { 0L },
        )

    private suspend fun page(presentation: WebPresentationRow) = storage.read(workspaceId, presentation.id)!!.decodeToString()

    @AfterTest
    fun tearDown() {
        db.webPresentationJobEntityQueries.deleteByWorkspaceId(workspaceId)
        db.webPresentationsOfWorkspace(workspaceId).forEach { db.deleteWebPresentation(it.id, workspaceId) }
    }

    private val s1 = EditedSlideApi("s1", listOf(WebPresentationFieldApi("title", "Fight club")))
    private val s2 = EditedSlideApi("s2", listOf(WebPresentationFieldApi("title", "Rules")))
    private val s3 = EditedSlideApi("s3", listOf(WebPresentationFieldApi("title", "Thanks")))

    private fun new(instruction: String = "") = EditedSlideApi(instruction = instruction)

    @Test
    fun `slides added and removed and texts changed at once are made, checked, reviewed and published`() = runTest {
        val presentation = published()
        val changed = deck("s1" to "Book club", "s4" to "Who comes", "s3" to "Thanks", "s5" to "Next steps")
        val ai = ScriptedAi(pages = listOf(changed))
        val renderer = CountingRenderer()
        val stages = mutableListOf<String>()
        val bookClub = EditedSlideApi("s1", listOf(WebPresentationFieldApi("title", "Book club")))

        val result = editor(ai, renderer).edit(workspaceId, presentation.id, "user-2", listOf(bookClub, new("who comes"), s3, new())) {
            stages += it
        }

        val updated = assertIs<WebPresentationGenerator.Result.Published>(result).presentation
        assertEquals(presentation.id, updated.id)
        assertEquals(presentation.url, updated.url)
        assertEquals(changed, page(presentation))
        val prompt = ai.prompts.first()
        assertTrue(prompt.startsWith("You change"))
        assertTrue(prompt.contains("exactly these 4 slides"))
        assertTrue(prompt.contains("2. \"s4\": NEW"))
        assertTrue(prompt.contains("who comes"))
        assertTrue(prompt.contains("4. \"s5\": NEW"))
        assertTrue(prompt.contains("Remove these slides") && prompt.contains("\"s2\" (it says \"Rules\")"))
        // The edited text is already in the page the AI gets.
        assertTrue(prompt.contains("Book club"))
        // The original is counted, then pictured from the slide before the first change; both new slides are reviewed.
        assertEquals(0, renderer.rendered[0].steps)
        assertEquals(0, renderer.rendered[1].from)
        assertEquals(listOf(3), ai.reviewImages)
        assertEquals(
            listOf(WebPresentationJobStatus.WRITING, WebPresentationJobStatus.CHECKING, WebPresentationJobStatus.PUBLISHING),
            stages
        )
    }

    @Test
    fun `a page that changes a kept slide goes back to the AI with the problem`() = runTest {
        val presentation = published()
        val touched = deck("s1" to "Fight club!", "s4" to "Hi", "s2" to "Rules", "s3" to "Thanks")
        val good = deck("s1" to "Fight club", "s4" to "Hi", "s2" to "Rules", "s3" to "Thanks")
        val ai = ScriptedAi(pages = listOf(touched, good))

        val result = editor(ai).edit(workspaceId, presentation.id, "user-1", listOf(s1, new(), s2, s3))

        assertIs<WebPresentationGenerator.Result.Published>(result)
        val repair = ai.prompts.single { it.startsWith("A presentation page was changed") }
        assertTrue(repair.contains("must stay exactly as in the content given: s1"))
        assertEquals(good, page(presentation))
    }

    @Test
    fun `a slide is removed without a review`() = runTest {
        val presentation = published()
        val removed = deck("s1" to "Fight club", "s3" to "Thanks")
        val ai = ScriptedAi(pages = listOf(removed))

        val result = editor(ai).edit(workspaceId, presentation.id, "user-1", listOf(s1, s3))

        assertIs<WebPresentationGenerator.Result.Published>(result)
        assertEquals(removed, page(presentation))
        assertTrue(ai.prompts.single().contains("\"s2\" (it says \"Rules\")"))
        assertEquals(emptyList(), ai.reviewImages)
    }

    @Test
    fun `a page whose deck still counts the removed slide is never published`() = runTest {
        val presentation = published()
        val stillThree = deck("s1" to "Fight club", "s3" to "Thanks", count = 3)
        val ai = ScriptedAi(pages = listOf(stillThree, stillThree, stillThree))

        val result = editor(ai).edit(workspaceId, presentation.id, "user-1", listOf(s1, s3))

        assertIs<WebPresentationGenerator.Result.Error>(result)
        assertTrue(ai.prompts.last().contains("count is 3; with the changes it must be 2"))
        assertEquals(3, ai.prompts.size)
        assertEquals(original, page(presentation))
    }

    @Test
    fun `a presentation changed while the AI worked is left as it is`() = runTest {
        val presentation = published()
        val newer = deck("s1" to "Fight club", "s2" to "New rules", "s3" to "Thanks")
        val ai = ScriptedAi(pages = listOf(deck("s1" to "Fight club", "s3" to "Thanks")))

        val result = editor(ai, onDocument = { storage.store(workspaceId, presentation.id, newer.toByteArray()) })
            .edit(workspaceId, presentation.id, "user-1", listOf(s1, s3))

        assertEquals(WebPresentationsService.CHANGED_MEANWHILE, assertIs<WebPresentationGenerator.Result.Invalid>(result).message)
        assertEquals(newer, page(presentation))
    }

    @Test
    fun `the last slide can't be removed, nor a page without texts be changed`() = runTest {
        val single = published(deck("s1" to "Only"))
        val ai = ScriptedAi()
        assertIs<WebPresentationGenerator.Result.Invalid>(editor(ai).edit(workspaceId, single.id, "user-1", emptyList()))

        val claude = published("<!doctype html><html><body><h1>Hi</h1></body></html>")
        assertIs<WebPresentationGenerator.Result.Invalid>(editor(ai).edit(workspaceId, claude.id, "user-1", listOf(new())))
        assertTrue(ai.prompts.isEmpty())
    }

    private fun TestScope.jobs(ai: ScriptedAi, hold: CompletableDeferred<Unit>? = null, dailyEditLimit: Int = 30) =
        WebPresentationJobs(
            db = db,
            generator = { error("not used") },
            slideEditor = { editor(ai, onDocument = { hold?.await() }) },
            scope = this,
            now = { 1_000L },
            dailyEditLimit = dailyEditLimit,
        )

    @Test
    fun `one change of a presentation runs at a time, and the job ends with the presentation`() = runTest(StandardTestDispatcher()) {
        val presentation = published()
        val hold = CompletableDeferred<Unit>()
        val jobs = jobs(ScriptedAi(pages = listOf(deck("s1" to "Fight club", "s3" to "Thanks"))), hold)

        val started = assertIs<WebPresentationJobs.Start.Started>(jobs.startSlideChange(presentation, "user-1", listOf(s1, s3)))
        assertEquals(presentation.id, started.job.presentationId)
        assertEquals(WebPresentationJobs.KIND_SLIDES, started.job.kind)
        assertEquals("doc-1", started.job.documentId)
        assertIs<WebPresentationJobs.Start.Busy>(jobs.startSlideChange(presentation, "user-2", listOf(new(), s1, s2, s3)))

        hold.complete(Unit)
        started.running!!.join()
        val done = assertNotNull(jobs.job(started.job.id, workspaceId))
        assertEquals(WebPresentationJobStatus.DONE, done.status)
        assertEquals(presentation.id, done.presentationId)
    }

    @Test
    fun `a person can change slides only so many times a day, apart from making presentations`() = runTest(StandardTestDispatcher()) {
        val presentation = published()
        val jobs = jobs(ScriptedAi(pages = emptyList()), dailyEditLimit = 1)

        assertIs<WebPresentationJobs.Start.Started>(jobs.startSlideChange(presentation, "user-1", listOf(s1, s3)))
            .running!!.join()

        assertIs<WebPresentationJobs.Start.LimitReached>(jobs.startSlideChange(presentation, "user-1", listOf(s1, s3)))
        assertIs<WebPresentationJobs.Start.Started>(jobs.start(workspaceId, "doc-1", "user-1", null))
    }
}
