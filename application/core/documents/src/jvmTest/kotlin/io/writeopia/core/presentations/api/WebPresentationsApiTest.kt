package io.writeopia.core.presentations.api

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.writeopia.commonui.sharing.ItemAccess
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.workspace.Workspace
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class WebPresentationsApiTest {

    private val presentationJson =
        """{"id":"p1","documentId":"d1","title":"Sky","url":"https://pages.test/p1","sizeBytes":12,"createdAt":1,"updatedAt":2}"""

    private val requests = mutableListOf<HttpRequestData>()

    private fun api(handler: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        WebPresentationsApi(
            HttpClient(
                MockEngine { request ->
                    requests.add(request)
                    handler(request)
                }
            ),
            "https://api.example.com"
        )

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun `publishes the page of a document`() = runTest {
        val api = api { respond("""{"presentation":$presentationJson}""", HttpStatusCode.Created, jsonHeaders) }

        val result = api.publish("w1", "d1", "Sky", "<html></html>", presentationId = "p1")

        val request = requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("/api/docs/workspace/w1/document/d1/web-presentations", request.url.encodedPath)
        val body = (request.body as TextContent).text
        assertTrue(body.contains("\"html\":\"<html></html>\"") && body.contains("\"presentationId\":\"p1\""))
        assertEquals(
            WebPresentation("p1", "d1", "Sky", "https://pages.test/p1", updatedAt = 2, createdAt = 1),
            assertIs<ResultData.Complete<WebPresentation>>(result).data
        )
    }

    @Test
    fun `the backend's reason comes back as the error`() = runTest {
        val api = api { respond("""{"error":"The title is required."}""", HttpStatusCode.BadRequest, jsonHeaders) }

        val result = api.publish("w1", "d1", " ", "<html></html>")

        assertEquals("The title is required.", assertIs<ResultData.Error<*>>(result).exception?.message)
    }

    @Test
    fun `a free account is told publishing is premium`() = runTest {
        val api = api { respond("", HttpStatusCode.Forbidden) }

        val result = api.publish("w1", "d1", "Sky", "<html></html>")

        assertEquals(
            "Presentations need a premium account in an online workspace.",
            assertIs<ResultData.Error<*>>(result).exception?.message
        )
    }

    /** The generate route with its job: the POST answers [post], each GET the next of [jobs]. */
    private fun generatingApi(
        post: Pair<String, HttpStatusCode>,
        vararg jobs: Pair<String, HttpStatusCode>
    ): Pair<WebPresentationsApi, MutableList<Long>> {
        val sleeps = mutableListOf<Long>()
        var clock = 0L
        val queue = ArrayDeque(jobs.toList())
        val api = WebPresentationsApi(
            clientProvider = {
                HttpClient(
                    MockEngine { request ->
                        requests.add(request)
                        val (body, status) = if (request.method ==
                            HttpMethod.Post
                        ) {
                            post
                        } else {
                            queue.removeFirstOrNull() ?: ("" to HttpStatusCode.InternalServerError)
                        }
                        respond(body, status, jsonHeaders)
                    }
                )
            },
            baseUrl = "https://api.example.com",
            sleep = {
                sleeps += it
                clock += it
            },
            now = { clock },
        )
        return api to sleeps
    }

    private fun job(status: String, extra: String = "") =
        """{"id":"j1","documentId":"d1","status":"$status"$extra}"""

    @Test
    fun `starts the job and follows it until the page is published`() = runTest {
        val (api, sleeps) = generatingApi(
            job("queued") to HttpStatusCode.Accepted,
            job("planning") to HttpStatusCode.OK,
            job("writing") to HttpStatusCode.OK,
            job("writing") to HttpStatusCode.OK,
            job("done", ""","presentation":$presentationJson""") to HttpStatusCode.OK,
        )
        val stages = mutableListOf<String>()

        val result = api.generate("w1", "d1") { stages += it }

        assertEquals("p1", assertIs<ResultData.Complete<WebPresentation>>(result).data.id)
        assertEquals(listOf("queued", "planning", "writing", "done"), stages)
        assertEquals(
            listOf("/api/docs/workspace/w1/document/d1/web-presentations/generate") +
                List(4) { "/api/docs/workspace/w1/web-presentation-job/j1" },
            requests.map { it.url.encodedPath }
        )
        assertEquals(List(4) { 2_000L }, sleeps)
    }

    @Test
    fun `a presentation from a brief starts at the workspace and is followed like the others`() = runTest {
        val (api, _) = generatingApi(
            job("queued") to HttpStatusCode.Accepted,
            job("done", ""","presentation":$presentationJson""") to HttpStatusCode.OK,
        )

        val result = api.generateFromBrief("w1", title = "Sky", brief = "Ten slides about the sky", folderId = "f1")

        assertEquals("p1", assertIs<ResultData.Complete<WebPresentation>>(result).data.id)
        val start = requests.first()
        assertEquals("/api/docs/workspace/w1/web-presentations/generate", start.url.encodedPath)
        val body = (start.body as TextContent).text
        assertTrue(body.contains("\"brief\":\"Ten slides about the sky\"") && body.contains("\"folderId\":\"f1\""))
        assertEquals("/api/docs/workspace/w1/web-presentation-job/j1", requests.last().url.encodedPath)
    }

    @Test
    fun `the offline workspace makes no presentation from a brief`() = runTest {
        val api = api { error("No request expected") }

        val result = api.generateFromBrief(Workspace.disconnectedWorkspace().id, title = "Sky", brief = "Sky")

        assertIs<ResultData.Error<WebPresentation>>(result)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `a failed job comes back with its reason`() = runTest {
        val (api, _) = generatingApi(
            job("queued") to HttpStatusCode.Accepted,
            job("failed", ""","error":"The AI could not make a presentation that works. Please try again."""") to HttpStatusCode.OK,
        )

        assertEquals(
            "The AI could not make a presentation that works. Please try again.",
            assertIs<ResultData.Error<*>>(api.generate("w1", "d1")).exception?.message
        )
    }

    @Test
    fun `a read that fails once is tried again, three in a row give up`() = runTest {
        val (once, _) = generatingApi(
            job("queued") to HttpStatusCode.Accepted,
            "" to HttpStatusCode.BadGateway,
            job("done", ""","presentation":$presentationJson""") to HttpStatusCode.OK,
        )
        assertIs<ResultData.Complete<WebPresentation>>(once.generate("w1", "d1"))

        val (lost, _) = generatingApi(
            job("queued") to HttpStatusCode.Accepted,
            "" to HttpStatusCode.BadGateway,
            "" to HttpStatusCode.ServiceUnavailable,
            "" to HttpStatusCode.GatewayTimeout,
        )
        assertEquals(
            "The connection was lost. Please try again.",
            assertIs<ResultData.Error<*>>(lost.generate("w1", "d1")).exception?.message
        )
    }

    @Test
    fun `a 4xx while following the job ends it at once, like the Mac app`() = runTest {
        val (api, _) = generatingApi(job("queued") to HttpStatusCode.Accepted, "bad" to HttpStatusCode.BadRequest)

        assertEquals("bad", assertIs<ResultData.Error<*>>(api.generate("w1", "d1")).exception?.message)
        assertEquals(2, requests.size)
    }

    @Test
    fun `the daily limit says so`() = runTest {
        val (api, _) = generatingApi(
            """{"error":"You reached today's limit of presentations. Try again tomorrow."}""" to HttpStatusCode.TooManyRequests
        )

        assertEquals(
            "You reached today's limit of presentations. Try again tomorrow.",
            assertIs<ResultData.Error<*>>(api.generate("w1", "d1")).exception?.message
        )
    }

    @Test
    fun `a job gone from the backend, and one that takes too long, end with an error`() = runTest {
        val (gone, _) = generatingApi(job("queued") to HttpStatusCode.Accepted, "" to HttpStatusCode.NotFound)
        assertEquals(
            "The presentation could not be found. Please try again.",
            assertIs<ResultData.Error<*>>(gone.generate("w1", "d1")).exception?.message
        )

        val (slow, sleeps) = generatingApi(job("queued") to HttpStatusCode.Accepted, *Array(200) { job("writing") to HttpStatusCode.OK })
        assertEquals(
            "The presentation is taking too long. It will show in the documents menu if it finishes.",
            assertIs<ResultData.Error<*>>(slow.generate("w1", "d1")).exception?.message
        )
        assertEquals(6 * 60 * 1000L, sleeps.sum())
    }

    @Test
    fun `a document not synced yet is told to sync`() = runTest {
        val (api, _) = generatingApi(
            """{"error":"The document was not found on the server. Sync it and try again."}""" to HttpStatusCode.NotFound
        )

        assertEquals(
            "The document was not found on the server. Sync it and try again.",
            assertIs<ResultData.Error<*>>(api.generate("w1", "d1")).exception?.message
        )
        assertEquals(1, requests.size)
    }

    @Test
    fun `the offline workspace generates nothing`() = runTest {
        val api = api { respond("", HttpStatusCode.OK) }

        val result = api.generate(io.writeopia.sdk.models.workspace.Workspace.disconnectedWorkspace().id, "d1")

        assertIs<ResultData.Error<*>>(result)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `the stages read like the Mac app`() {
        assertEquals("Planning the presentation…", WebPresentationsApi.stageText("planning"))
        assertEquals("Fixing what didn't look right…", WebPresentationsApi.stageText("fixing"))
        assertEquals("Working…", WebPresentationsApi.stageText("something new"))
    }

    @Test
    fun `lists and deletes`() = runTest {
        val api = api { request ->
            if (request.method == HttpMethod.Get) {
                respond("""{"presentations":[$presentationJson]}""", HttpStatusCode.OK, jsonHeaders)
            } else {
                respond("", HttpStatusCode.OK)
            }
        }

        val listed = api.presentations("w1", "d1")
        val removed = api.delete("w1", "p1")

        assertEquals(listOf("p1"), assertIs<ResultData.Complete<List<WebPresentation>>>(listed).data.map { it.id })
        assertIs<ResultData.Complete<Unit>>(removed)
        assertEquals("/api/docs/workspace/w1/web-presentation/p1", requests.last().url.encodedPath)
        assertEquals(HttpMethod.Delete, requests.last().method)
    }

    @Test
    fun `a presentation opens where the backend says, even with a public link kept here`() = runTest {
        val api = api { respond("""{"url":"https://signed.test/p1?key=1"}""", HttpStatusCode.OK, jsonHeaders) }

        for (kept in listOf("", "https://pages.test/p1")) {
            val link = api.link("w1", "p1", kept)
            assertEquals("https://signed.test/p1?key=1", assertIs<ResultData.Complete<String>>(link).data)
            assertEquals("/api/docs/workspace/w1/web-presentation/p1/link", requests.last().url.encodedPath)
        }
    }

    @Test
    fun `the public link kept here opens only when the backend doesn't answer`() = runTest {
        val down = api { respond("", HttpStatusCode.BadGateway) }
        val kept = down.link("w1", "p1", "https://pages.test/p1")
        assertEquals("https://pages.test/p1", assertIs<ResultData.Complete<String>>(kept).data)
        assertIs<ResultData.Error<*>>(down.link("w1", "p1", ""))

        val deleted = api { respond("", HttpStatusCode.NotFound) }
        assertIs<ResultData.Error<*>>(deleted.link("w1", "p1", "https://pages.test/p1"))
    }

    @Test
    fun `the offline workspace sends nothing`() = runTest {
        val api = api { error("no request expected") }
        val offline = Workspace.disconnectedWorkspace().id

        assertIs<ResultData.Error<*>>(api.link(offline, "p1", "https://pages.test/p1"))
        assertIs<ResultData.Error<*>>(api.setPublished(offline, "p1", published = true))
        assertIs<ResultData.Error<*>>(api.sharing("p1") { offline }.share("bob@example.com"))
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `publishing sends only the flag`() = runTest {
        val api = api { respond("""{"presentation":$presentationJson}""", HttpStatusCode.OK, jsonHeaders) }

        val result = api.setPublished("w1", "p1", published = true)

        assertTrue(assertIs<ResultData.Complete<WebPresentation>>(result).data.isPublished)
        assertEquals(HttpMethod.Put, requests.single().method)
        val body = (requests.single().body as TextContent).text
        assertTrue("\"published\":true" in body && "talks" !in body && "favorite\":true" !in body)
    }

    private val accessJson =
        """{"visibility":"workspace","link":"https://app.test/shared/presentation/p1","people":[{"id":"a1","email":"bob@example.com","createdAt":1}]}"""

    @Test
    fun `sharing sends the email and reads who may open it`() = runTest {
        val api = api { respond(accessJson, HttpStatusCode.OK, jsonHeaders) }
        val sharing = api.sharing("p1") { "w1" }

        val access = assertIs<ResultData.Complete<ItemAccess>>(sharing.share("bob@example.com")).data
        assertFalse(access.isPublic)
        assertEquals("https://app.test/shared/presentation/p1", access.link)
        assertEquals(listOf(ItemAccess.Person("a1", "bob@example.com")), access.people)
        assertEquals("/api/docs/workspace/w1/web-presentation/p1/access", requests.single().url.encodedPath)
        assertEquals("""{"email":"bob@example.com"}""", (requests.single().body as TextContent).text)

        sharing.remove("a1")
        assertEquals(HttpMethod.Delete, requests.last().method)
        assertEquals("/api/docs/workspace/w1/web-presentation/p1/access/a1", requests.last().url.encodedPath)
    }

    @Test
    fun `a refused email says why`() = runTest {
        val api = api { respond("""{"error":"Enter a valid email address."}""", HttpStatusCode.BadRequest, jsonHeaders) }

        val result = api.sharing("p1") { "w1" }.share("bob")

        assertEquals("Enter a valid email address.", assertIs<ResultData.Error<ItemAccess>>(result).exception?.message)
    }
}
