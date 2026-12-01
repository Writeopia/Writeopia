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
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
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
            "Publishing presentations needs a premium account in an online workspace.",
            assertIs<ResultData.Error<*>>(result).exception?.message
        )
    }

    @Test
    fun `asks the cloud AI for a presentation and returns the published page`() = runTest {
        val api = api { respond("""{"presentation":$presentationJson}""", HttpStatusCode.Created, jsonHeaders) }

        val result = api.generate("w1", "d1")

        val request = requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("/api/docs/workspace/w1/document/d1/web-presentations/generate", request.url.encodedPath)
        assertEquals("p1", assertIs<ResultData.Complete<WebPresentation>>(result).data.id)
    }

    @Test
    fun `a document not synced yet is told to sync`() = runTest {
        val api = api {
            respond(
                """{"error":"The document was not found on the server. Sync it and try again."}""",
                HttpStatusCode.NotFound,
                jsonHeaders
            )
        }

        val result = api.generate("w1", "d1")

        assertEquals(
            "The document was not found on the server. Sync it and try again.",
            assertIs<ResultData.Error<*>>(result).exception?.message
        )
    }

    @Test
    fun `a gateway timeout says the AI took too long`() = runTest {
        val api = api { respond("upstream request timeout", HttpStatusCode.GatewayTimeout) }

        val result = api.generate("w1", "d1")

        assertEquals(
            "The AI took too long to write the slides. Please try again.",
            assertIs<ResultData.Error<*>>(result).exception?.message
        )
    }

    @Test
    fun `the offline workspace generates nothing`() = runTest {
        val api = api { respond("", HttpStatusCode.OK) }

        val result = api.generate(io.writeopia.sdk.models.workspace.Workspace.disconnectedWorkspace().id, "d1")

        assertIs<ResultData.Error<*>>(result)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `lists and unpublishes`() = runTest {
        val api = api { request ->
            if (request.method == HttpMethod.Get) {
                respond("""{"presentations":[$presentationJson]}""", HttpStatusCode.OK, jsonHeaders)
            } else {
                respond("", HttpStatusCode.OK)
            }
        }

        val listed = api.presentations("w1", "d1")
        val removed = api.unpublish("w1", "p1")

        assertEquals(listOf("p1"), assertIs<ResultData.Complete<List<WebPresentation>>>(listed).data.map { it.id })
        assertIs<ResultData.Complete<Unit>>(removed)
        assertEquals("/api/docs/workspace/w1/web-presentation/p1", requests.last().url.encodedPath)
        assertEquals(HttpMethod.Delete, requests.last().method)
    }
}
