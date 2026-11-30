package io.writeopia.api.gateway

import io.ktor.client.call.body
import io.ktor.client.plugins.HttpRedirect
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import io.writeopia.api.geteway.configurePersistence
import io.writeopia.api.geteway.module
import io.writeopia.sdk.serialization.request.PublishWebPresentationRequest
import io.writeopia.sdk.serialization.response.PublishWebPresentationResponse
import io.writeopia.sdk.serialization.response.WebPresentationsResponse
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class WebPresentationsIntegrationTest {

    private val db = configurePersistence()

    private val workspaceId = "ws-web-${UUID.randomUUID()}"
    private val documentId = "doc-web-${UUID.randomUUID()}"
    private val base = "/api/docs/workspace/$workspaceId"

    private val page = "<!doctype html><html><body><section>Slide 1</section></body></html>"

    @Test
    fun `a published presentation is listed, opens by its public link and comes down when unpublished`() = testApplication {
        application { module(db, debugMode = true) }
        val client = defaultClient()

        val published = client.post("$base/document/$documentId/web-presentations") {
            contentType(ContentType.Application.Json)
            setBody(PublishWebPresentationRequest(title = "  Roadmap  ", html = page))
        }
        assertEquals(HttpStatusCode.Created, published.status)
        val presentation = assertNotNull(published.body<PublishWebPresentationResponse>().presentation)
        assertEquals("Roadmap", presentation.title)
        assertEquals(documentId, presentation.documentId)
        assertEquals(page.toByteArray().size.toLong(), presentation.sizeBytes)
        assertTrue(presentation.url.endsWith("/api/presentation/${presentation.id}"))

        val listed = client.get("$base/document/$documentId/web-presentations").body<WebPresentationsResponse>()
        assertEquals(listOf(presentation.id), listed.presentations.map { it.id })

        // Debug mode: the backend serves the page itself, in a sandbox of its own origin.
        val public = client.get("/api/presentation/${presentation.id}")
        assertEquals(HttpStatusCode.OK, public.status)
        assertEquals(page, public.bodyAsText())
        assertTrue(assertNotNull(public.headers["Content-Security-Policy"]).startsWith("sandbox allow-scripts"))

        assertEquals(HttpStatusCode.OK, client.delete("$base/web-presentation/${presentation.id}").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/presentation/${presentation.id}").status)
        assertTrue(
            client.get("$base/document/$documentId/web-presentations").body<WebPresentationsResponse>()
                .presentations.isEmpty()
        )
    }

    @Test
    fun `publishing again keeps the id and the link`() = testApplication {
        application { module(db, debugMode = true) }
        val client = defaultClient()

        val first = client.post("$base/document/$documentId/web-presentations") {
            contentType(ContentType.Application.Json)
            setBody(PublishWebPresentationRequest(title = "Draft", html = page))
        }.body<PublishWebPresentationResponse>().presentation!!

        val again = client.post("$base/document/$documentId/web-presentations") {
            contentType(ContentType.Application.Json)
            setBody(PublishWebPresentationRequest(title = "Final", html = "<html>v2</html>", presentationId = first.id))
        }
        assertEquals(HttpStatusCode.OK, again.status)
        val second = again.body<PublishWebPresentationResponse>().presentation!!
        assertEquals(first.id, second.id)
        assertEquals(first.url, second.url)
        assertEquals(first.createdAt, second.createdAt)
        assertEquals("Final", second.title)
        assertEquals("<html>v2</html>", client.get("/api/presentation/${first.id}").bodyAsText())

        client.delete("$base/web-presentation/${first.id}")
    }

    @Test
    fun `a presentation of another document or an unknown one can't be replaced`() = testApplication {
        application { module(db, debugMode = true) }
        val client = defaultClient()

        val unknown = client.post("$base/document/$documentId/web-presentations") {
            contentType(ContentType.Application.Json)
            setBody(PublishWebPresentationRequest(title = "T", html = page, presentationId = "missing"))
        }
        assertEquals(HttpStatusCode.NotFound, unknown.status)

        val first = client.post("$base/document/$documentId/web-presentations") {
            contentType(ContentType.Application.Json)
            setBody(PublishWebPresentationRequest(title = "T", html = page))
        }.body<PublishWebPresentationResponse>().presentation!!
        val elsewhere = client.post("$base/document/other-document/web-presentations") {
            contentType(ContentType.Application.Json)
            setBody(PublishWebPresentationRequest(title = "T", html = page, presentationId = first.id))
        }
        assertEquals(HttpStatusCode.BadRequest, elsewhere.status)

        client.delete("$base/web-presentation/${first.id}")
    }

    @Test
    fun `an empty page, a blank title or a page too large are refused`() = testApplication {
        application { module(db, debugMode = true) }
        val client = defaultClient()

        suspend fun publish(title: String, html: String) =
            client.post("$base/document/$documentId/web-presentations") {
                contentType(ContentType.Application.Json)
                setBody(PublishWebPresentationRequest(title = title, html = html))
            }

        assertEquals(HttpStatusCode.BadRequest, publish("Title", "   ").status)
        assertEquals(HttpStatusCode.BadRequest, publish(" ", page).status)
        assertEquals(HttpStatusCode.PayloadTooLarge, publish("Title", "a".repeat(3 * 1024 * 1024 + 1)).status)
    }

    @Test
    fun `the public link of an unknown presentation is not found`() = testApplication {
        application { module(db, debugMode = true) }
        val client = createClient { install(HttpRedirect) { checkHttpMethod = false } }

        val response = client.get("/api/presentation/missing")
        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals(null, response.headers[HttpHeaders.Location])
    }

    @Test
    fun `a presentation is shown in its folder, and keeps it when published again without one`() = testApplication {
        application { module(db, debugMode = true) }
        val client = defaultClient()

        val inRoot = client.post("$base/document/$documentId/web-presentations") {
            contentType(ContentType.Application.Json)
            setBody(PublishWebPresentationRequest(title = "Top", html = page))
        }.body<PublishWebPresentationResponse>().presentation!!
        assertEquals("root", inRoot.folderId)

        val inFolder = client.post("$base/document/$documentId/web-presentations") {
            contentType(ContentType.Application.Json)
            setBody(PublishWebPresentationRequest(title = "Deck", html = page, folderId = "talks"))
        }.body<PublishWebPresentationResponse>().presentation!!
        assertEquals("talks", inFolder.folderId)

        val again = client.post("$base/document/$documentId/web-presentations") {
            contentType(ContentType.Application.Json)
            setBody(PublishWebPresentationRequest(title = "Deck v2", html = page, presentationId = inFolder.id))
        }.body<PublishWebPresentationResponse>().presentation!!
        assertEquals("talks", again.folderId)

        val workspace = client.get("$base/web-presentations").body<WebPresentationsResponse>().presentations
        assertEquals(setOf(inRoot.id to "root", inFolder.id to "talks"), workspace.map { it.id to it.folderId }.toSet())

        client.delete("$base/web-presentation/${inRoot.id}")
        client.delete("$base/web-presentation/${inFolder.id}")
    }
}
