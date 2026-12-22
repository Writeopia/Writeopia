package io.writeopia.notemenu.viewmodel

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.writeopia.ai.task.AiTaskManager
import io.writeopia.ai.task.AiTaskStatus
import io.writeopia.ai.task.AiTaskType
import io.writeopia.core.presentations.api.WebPresentationsApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PresentationEditorTest {

    private val content =
        """{"slides":[{"id":"s1","fields":[{"key":"title","text":"Create your fight club!"}]},""" +
            """{"id":"s2","fields":[{"key":"point1","text":"Every Friday at 15:00!"}]}]}"""

    private val presentation =
        """{"id":"p1","documentId":"d1","title":"Club","url":"https://pages.test/p1","sizeBytes":1,"createdAt":1,"updatedAt":2}"""

    private val sent = mutableListOf<String>()

    /** Completed once the changes of the slides reached the backend. */
    private val posted = CompletableDeferred<Unit>()

    private fun api(read: String = """{"editable":true,"content":$content}""", update: Pair<String, HttpStatusCode>? = null) =
        WebPresentationsApi(
            HttpClient(
                MockEngine { request ->
                    val json = headersOf(HttpHeaders.ContentType, "application/json")
                    if (request.method == HttpMethod.Put) {
                        sent += (request.body as TextContent).text
                        val (body, status) = update
                            ?: ("""{"editable":true,"content":$content,"presentation":$presentation}""" to HttpStatusCode.OK)
                        respond(body, status, json)
                    } else {
                        respond(read, HttpStatusCode.OK, json)
                    }
                }
            ),
            "https://api.test"
        )

    @Test
    fun `the texts are loaded, changed and sent, and the page is republished`() = runTest(UnconfinedTestDispatcher()) {
        val editor = PresentationEditor(this, api(), workspaceId = { "w1" }, dispatcher = UnconfinedTestDispatcher(testScheduler))

        editor.open("p1", "Club")
        val loaded = editor.state.first { it?.isLoading == false }!!
        assertEquals(listOf("Title", "Point 1"), loaded.slides!!.flatMap { slide -> slide.fields.map { it.label } })
        assertFalse(loaded.hasChanges)

        editor.update()
        assertTrue(sent.isEmpty())

        editor.setText(0, 0, "Start a book club")
        assertTrue(editor.state.value!!.hasChanges)
        editor.update()

        val updated = editor.state.first { it?.updated != null }!!
        assertEquals("https://pages.test/p1", updated.updated?.url)
        assertFalse(updated.hasChanges)
        assertTrue(sent.single().contains("\"Start a book club\"") && sent.single().contains("\"Every Friday at 15:00!\""))
    }

    @Test
    fun `a page without texts to edit says so`() = runTest(UnconfinedTestDispatcher()) {
        val editor =
            PresentationEditor(this, api(read = """{"editable":false}"""), workspaceId = {
                "w1"
            }, dispatcher = UnconfinedTestDispatcher(testScheduler))

        editor.open("p1", "By Claude Code")

        val state = editor.state.first { it?.isLoading == false }!!
        assertFalse(state.isEditable)
        assertNull(state.error)
    }

    @Test
    fun `the backend's reason is shown when an update is refused`() = runTest(UnconfinedTestDispatcher()) {
        val refused = """{"editable":true,"error":"The texts don't match the presentation: it may have changed. Open it again to edit."}"""
        val editor = PresentationEditor(
            this,
            api(update = refused to HttpStatusCode.BadRequest),
            workspaceId = { "w1" },
            dispatcher = UnconfinedTestDispatcher(testScheduler)
        )
        editor.open("p1", "Club")
        editor.state.first { it?.isLoading == false }

        editor.setText(1, 0, "Saturdays")
        editor.update()

        val state = editor.state.first { it?.error != null }!!
        assertEquals("The texts don't match the presentation: it may have changed. Open it again to edit.", state.error)
        // The edits are still there, to try again.
        assertTrue(state.hasChanges)
    }

    @Test
    fun `leaving with changes asks first`() = runTest(UnconfinedTestDispatcher()) {
        val editor = PresentationEditor(this, api(), workspaceId = { "w1" }, dispatcher = UnconfinedTestDispatcher(testScheduler))
        editor.open("p1", "Club")
        editor.state.first { it?.isLoading == false }
        editor.setText(0, 0, "Changed")

        editor.close()
        assertTrue(editor.state.value!!.askDiscard)
        editor.keepEditing()
        assertFalse(editor.state.value!!.askDiscard)

        editor.close(discard = true)
        assertNull(editor.state.value)
    }

    /**
     * Finished tasks stay in the list until the test ends. The mock HTTP engine answers on a real thread
     * while the manager's removal delay runs on virtual time, so a removal after a delay could take a
     * finished task away before the test sees its status.
     */
    private fun taskManager(dispatcher: CoroutineDispatcher, scope: CoroutineScope) =
        AiTaskManager(dispatcher = dispatcher, scope = scope, autoRemoveDelayMs = Long.MAX_VALUE)

    /** Answers like the backend while the AI changes slides: [jobAnswer] to the POST (once [hold] completes), then [after] as the texts. */
    private fun slidesApi(
        jobAnswer: Pair<String, HttpStatusCode>,
        after: String,
        hold: CompletableDeferred<Unit>? = null
    ): WebPresentationsApi {
        var changed = false
        return WebPresentationsApi(
            HttpClient(
                MockEngine { request ->
                    val json = headersOf(HttpHeaders.ContentType, "application/json")
                    val path = request.url.encodedPath
                    when {
                        request.method == HttpMethod.Post && path.endsWith("/slides") -> {
                            sent += "POST " + (request.body as TextContent).text
                            posted.complete(Unit)
                            hold?.await()
                            changed = jobAnswer.second == HttpStatusCode.Accepted
                            respond(jobAnswer.first, jobAnswer.second, json)
                        }

                        request.method == HttpMethod.Put -> {
                            sent += "PUT " + (request.body as TextContent).text
                            respond("""{"editable":true,"content":$content,"presentation":$presentation}""", HttpStatusCode.OK, json)
                        }

                        else -> respond("""{"editable":true,"content":${if (changed) after else content}}""", HttpStatusCode.OK, json)
                    }
                }
            ),
            "https://api.test"
        )
    }

    @Test
    fun `slides added and removed are sent with Update as an AI task, without blocking`() = runTest(UnconfinedTestDispatcher()) {
        val after = """{"slides":[{"id":"s3","fields":[{"key":"title","text":"Who comes"}]},""" +
            """{"id":"s1","fields":[{"key":"title","text":"Start a book club"}]}]}"""
        val done = """{"id":"j1","documentId":"d1","status":"done","presentation":$presentation}"""
        val hold = CompletableDeferred<Unit>()
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val tasks = taskManager(dispatcher, backgroundScope)
        val editor = PresentationEditor(this, slidesApi(done to HttpStatusCode.Accepted, after, hold), { "w1" }, dispatcher, tasks)
        editor.open("p1", "Club")
        editor.state.first { it?.isLoading == false }
        editor.setText(0, 0, "Start a book club")

        editor.askAddSlide(-1)
        assertEquals(-1, editor.state.value!!.addingAfter)
        editor.addSlide("  who comes, as a big list ")
        editor.removeSlide(2)

        // Nothing sent yet: the new slide waits in the list, the removed one is gone from it.
        val pending = editor.state.value!!
        assertTrue(sent.isEmpty())
        assertEquals(listOf(true, false), pending.slides!!.map { it.isNew })
        assertEquals("who comes, as a big list", pending.slides!![0].instruction)
        assertTrue(pending.changesSlides)

        editor.update()

        // The screen closes at once; the change is an AI task.
        assertNull(editor.state.value)
        val task = tasks.tasks.value.single()
        posted.await()
        assertEquals(AiTaskType.PRESENTATION, task.type)
        assertTrue(task.description.startsWith("Changing the slides of Club"))
        assertEquals(
            """POST {"slides":[{"instruction":"who comes, as a big list"},""" +
                """{"id":"s1","fields":[{"key":"title","text":"Start a book club"}]}]}""",
            sent.single()
        )

        // Opened again while the AI works: nothing to edit until it is done, then the new slides.
        editor.open("p1", "Club")
        assertTrue(editor.state.value!!.aiWorking)
        hold.complete(Unit)
        val reopened = editor.state.first { it?.isLoading == false }!!
        assertFalse(reopened.aiWorking)
        assertEquals(listOf("s3", "s1"), reopened.slides!!.map { it.id })
        // Done (and gone from the list once finished tasks are cleared).
        assertFalse(tasks.hasActiveTasks())
    }

    @Test
    fun `a refused change fails its AI task with the reason, and the last slide stays`() = runTest(UnconfinedTestDispatcher()) {
        val busy = """{"error":"The slides of this presentation are being changed. Wait until that is done."}"""
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val tasks = taskManager(dispatcher, backgroundScope)
        val editor = PresentationEditor(this, slidesApi(busy to HttpStatusCode.Conflict, content), { "w1" }, dispatcher, tasks)
        editor.open("p1", "Club")
        editor.state.first { it?.isLoading == false }

        editor.removeSlide(1)
        editor.removeSlide(0)
        assertEquals(listOf("s1"), editor.state.value!!.slides!!.map { it.id })
        editor.update()

        val failed = tasks.tasks.first { list -> list.any { it.status == AiTaskStatus.FAILED } }.single()
        assertEquals("The slides of this presentation are being changed. Wait until that is done.", failed.errorMessage)
        assertEquals("""POST {"slides":[{"id":"s1","fields":[{"key":"title","text":"Create your fight club!"}]}]}""", sent.single())
    }

    @Test
    fun `keys read as labels`() {
        assertEquals("Title", EditableField("title", "").label)
        assertEquals("Point 1", EditableField("point1", "").label)
        assertEquals("Sub title", EditableField("subTitle", "").label)
        assertEquals("Call to action", EditableField("call_to_action", "").label)
    }
}
