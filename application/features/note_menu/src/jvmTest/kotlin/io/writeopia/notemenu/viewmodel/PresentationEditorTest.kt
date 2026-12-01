package io.writeopia.notemenu.viewmodel

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.writeopia.core.presentations.api.WebPresentationsApi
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

    /** Answers like the backend while the AI changes slides: [jobAnswer] to the POST, then [after] as the texts. */
    private fun slidesApi(jobAnswer: Pair<String, HttpStatusCode>, after: String): WebPresentationsApi {
        var changed = false
        return WebPresentationsApi(
            HttpClient(
                MockEngine { request ->
                    val json = headersOf(HttpHeaders.ContentType, "application/json")
                    val path = request.url.encodedPath
                    when {
                        request.method == HttpMethod.Post && path.endsWith("/slides") -> {
                            sent += "POST " + (request.body as TextContent).text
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
    fun `a slide is added by the AI after the texts typed are sent, and the new texts are read`() = runTest(UnconfinedTestDispatcher()) {
        val after = """{"slides":[{"id":"s1","fields":[{"key":"title","text":"Start a book club"}]},""" +
            """{"id":"s3","fields":[{"key":"title","text":"Who comes"}]},""" +
            """{"id":"s2","fields":[{"key":"point1","text":"Every Friday at 15:00!"}]}]}"""
        val done = """{"id":"j1","documentId":"d1","status":"done","presentation":$presentation}"""
        val editor = PresentationEditor(
            this,
            slidesApi(done to HttpStatusCode.Accepted, after),
            workspaceId = { "w1" },
            dispatcher = UnconfinedTestDispatcher(testScheduler)
        )
        editor.open("p1", "Club")
        editor.state.first { it?.isLoading == false }
        editor.setText(0, 0, "Start a book club")

        editor.askAddSlide(0)
        assertEquals(0, editor.state.value!!.addingAfter)
        editor.addSlide("  who comes ")

        val state = editor.state.first { it?.updated != null }!!
        assertNull(state.slideChange)
        assertEquals(listOf("s1", "s3", "s2"), state.slides!!.map { it.id })
        assertFalse(state.hasChanges)
        assertTrue(sent[0].startsWith("PUT ") && sent[0].contains("Start a book club"))
        assertEquals("""POST {"action":"add","slideId":"s1","instruction":"who comes"}""", sent[1])
    }

    @Test
    fun `a slide is removed after a confirmation, and a refusal is shown`() = runTest(UnconfinedTestDispatcher()) {
        val busy = """{"error":"The slides of this presentation are being changed. Wait until that is done."}"""
        val editor = PresentationEditor(
            this,
            slidesApi(busy to HttpStatusCode.Conflict, content),
            workspaceId = { "w1" },
            dispatcher = UnconfinedTestDispatcher(testScheduler)
        )
        editor.open("p1", "Club")
        editor.state.first { it?.isLoading == false }

        editor.askRemoveSlide(1)
        assertEquals(1, editor.state.value!!.removing)
        editor.removeSlide()

        val state = editor.state.first { it?.error != null }!!
        assertEquals("The slides of this presentation are being changed. Wait until that is done.", state.error)
        assertNull(state.removing)
        assertEquals("""POST {"action":"remove","slideId":"s2"}""", sent.single())
    }

    @Test
    fun `keys read as labels`() {
        assertEquals("Title", EditableField("title", "").label)
        assertEquals("Point 1", EditableField("point1", "").label)
        assertEquals("Sub title", EditableField("subTitle", "").label)
        assertEquals("Call to action", EditableField("call_to_action", "").label)
    }
}
