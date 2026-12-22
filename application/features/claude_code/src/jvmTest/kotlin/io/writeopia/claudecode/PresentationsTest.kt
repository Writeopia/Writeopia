package io.writeopia.claudecode

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.writeopia.claudecode.mcp.McpHandler
import io.writeopia.core.presentations.api.WebPresentation
import io.writeopia.core.presentations.api.WebPresentationsApi
import io.writeopia.sdk.manager.WriteopiaManager
import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.utils.iterables.Rank
import io.writeopia.ui.manager.WriteopiaStateManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.putJsonObject
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime

@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTime::class)
class PresentationsTest {

    private var attached: WriteopiaStateManager? = null

    private class Published(
        val documentId: String,
        val title: String,
        val html: String,
        val presentationId: String?,
        val folderId: String?,
        val makePublic: Boolean,
    )

    private class FakePresentations : LivePresentations {
        val published = mutableListOf<Published>()
        val existing = mutableListOf<WebPresentation>()

        override suspend fun publish(
            documentId: String,
            title: String,
            html: String,
            presentationId: String?,
            folderId: String?,
            makePublic: Boolean,
        ): Result<WebPresentation> {
            published.add(Published(documentId, title, html, presentationId, folderId, makePublic))
            return Result.success(
                WebPresentation(
                    id = presentationId ?: "p1",
                    documentId = documentId,
                    title = title,
                    url = if (makePublic) "https://pages.test/presentations/ws/${presentationId ?: "p1"}/index.html" else "",
                    updatedAt = 1,
                    folderId = folderId ?: "kept",
                )
            )
        }

        override suspend fun list(documentId: String): Result<List<WebPresentation>> =
            Result.success(existing.filter { it.documentId == documentId })
    }

    private val presentations = FakePresentations()

    @BeforeTest
    fun setUp() {
        Rank.jitter = false
        // Other tests shorten it; the stop must hold here.
        ClaudeCodeBridge.stopCooldown = 60.seconds
        ClaudeCodeBridge.reset()
    }

    @AfterTest
    fun tearDown() {
        attached?.let(ClaudeCodeBridge::detach)
        ClaudeCodeBridge.reset()
    }

    private class Folders(private val known: Map<String, String> = emptyMap()) : LiveFolders {
        override fun currentFolderId(): String = "root"

        override suspend fun exists(folderId: String): Boolean = folderId == "root" || folderId == "talks"

        override suspend fun create(name: String, parentId: String): String = error("not used")

        override suspend fun list(): List<io.writeopia.claudecode.mcp.LiveFolder> = emptyList()

        override suspend fun documents(folderId: String): List<io.writeopia.claudecode.mcp.LiveDocument> = emptyList()

        override suspend fun folderOf(documentId: String): String? = known[documentId]
    }

    private fun openDocument(id: String, parentId: String = "root") {
        val now = Clock.System.now()
        val manager = WriteopiaStateManager.create(
            writeopiaManager = WriteopiaManager(),
            dispatcher = UnconfinedTestDispatcher(),
        ).apply {
            loadDocument(
                Document(
                    id = id,
                    content = mapOf(Rank.at(0) to StoryStep(type = StoryTypes.TITLE.type, text = "Roadmap")),
                    workspaceId = "",
                    createdAt = now,
                    lastUpdatedAt = now,
                    parentId = parentId,
                    lastSyncedAt = null,
                )
            )
        }
        ClaudeCodeBridge.attach(manager)
        attached = manager
    }

    private suspend fun call(
        name: String,
        arguments: Map<String, String>,
        live: LivePresentations? = presentations,
        folders: LiveFolders? = null,
        public: Boolean? = null,
    ): Pair<String, Boolean> {
        val body = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", 1)
            put("method", "tools/call")
            putJsonObject("params") {
                put("name", name)
                putJsonObject("arguments") {
                    arguments.forEach { (key, value) -> put(key, value) }
                    public?.let { put("public", it) }
                }
            }
        }
        val answer = McpHandler(
            LiveDocuments(
                openTimeout = 50.milliseconds,
                isLoading = MutableStateFlow(false),
                folders = folders,
                presentations = live,
            ),
            serverVersion = "test"
        ).handle(body.toString())!!
        val result = Json.parseToJsonElement(answer).jsonObject["result"]!!.jsonObject
        val text = result["content"]!!.jsonArray.single().jsonObject["text"]!!.jsonPrimitive.content
        return text to result["isError"]!!.jsonPrimitive.boolean
    }

    private val page = "<!doctype html><html><body><section>Slide</section></body></html>"

    @Test
    fun `a presentation is private unless Claude is told to publish it`() = runTest {
        openDocument("doc-open", parentId = "plans")

        val (text, isError) = call("publish_presentation", mapOf("title" to "Roadmap", "html" to page))

        assertTrue(!isError)
        assertEquals(
            "Saved \"Roadmap\" (presentation_id: p1) for the document doc-open, in the folder plans. It is private: " +
                "only the members of the workspace can open it, from its card in the documents menu of Writeopia, " +
                "where the person can also publish it. To change it, call publish_presentation again with this " +
                "presentation_id.",
            text
        )
        assertTrue(!presentations.published.single().makePublic)

        val (again, _) = call(
            "publish_presentation",
            mapOf("title" to "Roadmap", "html" to page, "document_id" to "doc-1", "presentation_id" to "p9")
        )
        assertEquals(
            "Saved the new version of \"Roadmap\" (presentation_id: p9), in the folder kept. It is private: only the " +
                "members of the workspace can open it, from its card in the documents menu of Writeopia, where the " +
                "person can also publish it.",
            again
        )
    }

    @Test
    fun `a presentation of the open document is published and its link returned`() = runTest {
        openDocument("doc-open", parentId = "plans")

        val (text, isError) = call("publish_presentation", mapOf("title" to " Roadmap ", "html" to page), public = true)

        assertTrue(!isError)
        assertEquals(
            "Published \"Roadmap\" (presentation_id: p1) for the document doc-open, in the folder plans: " +
                "https://pages.test/presentations/ws/p1/index.html\nAnyone with the link can open it. To change " +
                "it, call publish_presentation again with this presentation_id: the link stays the same.",
            text
        )
        val sent = presentations.published.single()
        assertEquals("doc-open", sent.documentId)
        assertEquals("Roadmap", sent.title)
        assertEquals(page, sent.html)
        assertNull(sent.presentationId)
        // A new presentation goes next to its document.
        assertEquals("plans", sent.folderId)
    }

    @Test
    fun `a new presentation of a document not on screen goes to the document's folder`() = runTest {
        call(
            "publish_presentation",
            mapOf("title" to "R", "html" to page, "document_id" to "d1"),
            folders = Folders(mapOf("d1" to "talks"))
        )

        assertEquals("talks", presentations.published.single().folderId)
    }

    @Test
    fun `the folder Claude names is used, when it exists`() = runTest {
        val (_, isError) = call(
            "publish_presentation",
            mapOf("title" to "R", "html" to page, "document_id" to "d1", "folder_id" to "talks"),
            folders = Folders()
        )
        assertTrue(!isError)
        assertEquals("talks", presentations.published.single().folderId)

        val (text, missing) = call(
            "publish_presentation",
            mapOf("title" to "R", "html" to page, "document_id" to "d1", "folder_id" to "nope"),
            folders = Folders()
        )
        assertTrue(missing)
        assertTrue(text.startsWith("Writeopia has no folder with the id nope."))
        assertEquals(1, presentations.published.size)
    }

    @Test
    fun `an unknown document's presentation goes to the top level`() = runTest {
        call("publish_presentation", mapOf("title" to "R", "html" to page, "document_id" to "d9"), folders = Folders())

        assertEquals("root", presentations.published.single().folderId)
    }

    @Test
    fun `publishing again with the presentation id keeps the link`() = runTest {
        val (text, isError) = call(
            "publish_presentation",
            mapOf("title" to "Roadmap", "html" to page, "document_id" to "doc-1", "presentation_id" to "p9"),
            public = true
        )

        assertTrue(!isError)
        assertEquals(
            "Published the new version of \"Roadmap\" (presentation_id: p9), in the folder kept: " +
                "https://pages.test/presentations/ws/p9/index.html\nThe link is the same as before; a browser may " +
                "show the old version for up to a minute.",
            text
        )
        assertEquals("p9", presentations.published.single().presentationId)
        // Published before: it keeps its folder.
        assertNull(presentations.published.single().folderId)
    }

    @Test
    fun `without a document open nor an id nothing is published`() = runTest {
        val (text, isError) = call("publish_presentation", mapOf("title" to "Roadmap", "html" to page))

        assertTrue(isError)
        assertTrue(text.startsWith("No document is open in Writeopia."))
        assertTrue(presentations.published.isEmpty())
    }

    @Test
    fun `the title and the page are required`() = runTest {
        assertEquals(
            "The html is required: the whole page of the presentation." to true,
            call("publish_presentation", mapOf("title" to "Roadmap", "document_id" to "d"))
        )
        assertEquals(
            "The title is required." to true,
            call("publish_presentation", mapOf("html" to page, "document_id" to "d"))
        )
    }

    @Test
    fun `a page too large is refused before reaching the cloud`() = runTest {
        val html = "a".repeat(LiveDocuments.MAX_PRESENTATION_BYTES + 1)

        val (text, isError) = call("publish_presentation", mapOf("title" to "Big", "html" to html, "document_id" to "d"))

        assertTrue(isError)
        assertTrue(text.startsWith("The page has ${html.length} bytes"))
        assertTrue(presentations.published.isEmpty())
    }

    @Test
    fun `the offline workspace can't publish`() = runTest {
        val api = WebPresentationsApi(HttpClient(MockEngine { error("no request expected") }), "https://api.test")
        val offline = ApiLivePresentations(api, onlineWorkspaceId = { null })

        val (text, isError) = call(
            "publish_presentation",
            mapOf("title" to "Roadmap", "html" to page, "document_id" to "d"),
            live = offline
        )

        assertTrue(isError)
        assertEquals(ApiLivePresentations.OFFLINE, text)
    }

    @Test
    fun `the cloud's reason is the tool error`() = runTest {
        val api = WebPresentationsApi(
            HttpClient(
                MockEngine {
                    respond(
                        """{"error":"The page is empty."}""",
                        HttpStatusCode.BadRequest,
                        headersOf(HttpHeaders.ContentType, "application/json")
                    )
                }
            ),
            "https://api.test"
        )

        val (text, isError) = call(
            "publish_presentation",
            mapOf("title" to "Roadmap", "html" to page, "document_id" to "d"),
            live = ApiLivePresentations(api, onlineWorkspaceId = { "ws" })
        )

        assertTrue(isError)
        assertEquals("The page is empty.", text)
    }

    @Test
    fun `a page asked to be public is saved, then published`() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val json = headersOf(HttpHeaders.ContentType, "application/json")

        fun presentation(url: String) =
            """{"presentation":{"id":"p1","documentId":"d","title":"Roadmap","url":"$url","sizeBytes":1,"createdAt":1,"updatedAt":1}}"""

        var publishing = HttpStatusCode.OK
        val api = WebPresentationsApi(
            HttpClient(
                MockEngine { request ->
                    requests.add(request)
                    if (request.method == HttpMethod.Post) {
                        respond(presentation(""), HttpStatusCode.Created, json)
                    } else {
                        respond(presentation("https://pages.test/p1"), publishing, json)
                    }
                }
            ),
            "https://api.test"
        )
        val live = ApiLivePresentations(api, onlineWorkspaceId = { "ws" })
        val arguments = mapOf("title" to "Roadmap", "html" to page, "document_id" to "d")

        val (text, isError) = call("publish_presentation", arguments, public = true, live = live)

        assertTrue(!isError)
        assertTrue("https://pages.test/p1" in text)
        assertEquals(listOf(HttpMethod.Post, HttpMethod.Put), requests.map { it.method })
        assertTrue("\"published\":true" in (requests.last().body as TextContent).text)

        // The page is saved: Claude is told its id, and not that it is private for sure.
        publishing = HttpStatusCode.InternalServerError
        val (reason, failed) = call("publish_presentation", arguments, public = true, live = live)
        assertTrue(failed)
        assertTrue("(presentation_id: p1) but making it public failed, so it may still be private" in reason)
    }

    @Test
    fun `right after the person stopped Claude nothing is published`() = runTest {
        ClaudeCodeBridge.stop()

        val (text, isError) = call("publish_presentation", mapOf("title" to "R", "html" to page, "document_id" to "d"))

        assertTrue(isError)
        assertEquals(McpHandler.STOPPED, text)
        assertTrue(presentations.published.isEmpty())
    }

    @Test
    fun `lists the presentations of a document`() = runTest {
        assertEquals(
            "The document d has no presentations. Make one with publish_presentation." to false,
            call("list_presentations", mapOf("document_id" to "d"))
        )

        presentations.existing.add(WebPresentation("p1", "d", "Roadmap", "https://pages.test/a", 1))
        presentations.existing.add(WebPresentation("p2", "d", "Q3", "", 2))

        assertEquals(
            "Presentations of the document d (2):\n" +
                "- \"Roadmap\" (presentation_id: p1): https://pages.test/a\n" +
                "- \"Q3\" (presentation_id: p2): private" to false,
            call("list_presentations", mapOf("document_id" to "d"))
        )
    }

    @Test
    fun `an app that can't publish says so`() = runTest {
        assertEquals(
            "This Writeopia app can't have presentations." to true,
            call("list_presentations", mapOf("document_id" to "d"), live = null)
        )
    }
}
