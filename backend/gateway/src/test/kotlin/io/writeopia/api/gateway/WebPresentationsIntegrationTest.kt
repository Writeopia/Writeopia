package io.writeopia.api.gateway

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpRedirect
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import io.writeopia.api.geteway.module
import io.writeopia.databse.configurePersistence
import io.writeopia.sdk.serialization.data.WebPresentationContentApi
import io.writeopia.sdk.serialization.data.WebPresentationFieldApi
import io.writeopia.sdk.serialization.data.WebPresentationSlideApi
import io.writeopia.sdk.serialization.request.GenerateWebPresentationRequest
import io.writeopia.sdk.serialization.request.GenerateBriefWebPresentationRequest
import io.writeopia.sdk.serialization.request.PublishWebPresentationRequest
import io.writeopia.sdk.serialization.request.ShareItemRequest
import io.writeopia.sdk.serialization.request.UpdateWebPresentationContentRequest
import io.writeopia.sdk.serialization.request.UpdateWebPresentationRequest
import io.writeopia.sdk.serialization.response.ItemAccessResponse
import io.writeopia.sdk.serialization.response.PublishWebPresentationResponse
import io.writeopia.sdk.serialization.response.SharedPresentationResponse
import io.writeopia.sdk.serialization.response.WebPresentationContentResponse
import io.writeopia.sdk.serialization.response.WebPresentationLinkResponse
import io.writeopia.sdk.serialization.response.WebPresentationsResponse
import java.util.Base64
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

class WebPresentationsIntegrationTest {

    private val db = configurePersistence()

    private val workspaceId = "ws-web-${UUID.randomUUID()}"
    private val documentId = "doc-web-${UUID.randomUUID()}"
    private val base = "/api/docs/workspace/$workspaceId"

    /** Favorites are per person: debug mode reads the user from the token (without checking it). */
    private val sameUser = listOf("""{"alg":"none"}""", """{"userId":"web-presentations-user"}""")
        .joinToString(".", postfix = ".sig") { part -> Base64.getUrlEncoder().withoutPadding().encodeToString(part.toByteArray()) }

    private val page = "<!doctype html><html><body><section>Slide 1</section></body></html>"

    private suspend fun HttpClient.setPublished(id: String, published: Boolean) =
        put("$base/web-presentation/$id") {
            contentType(ContentType.Application.Json)
            setBody(UpdateWebPresentationRequest(published = published))
        }.body<PublishWebPresentationResponse>().presentation!!

    /** The page a member of the workspace opens, whether the presentation is public or not. */
    private suspend fun HttpClient.openAsMember(id: String): String {
        val url = get("$base/web-presentation/$id/link").body<WebPresentationLinkResponse>().url!!
        return get(url.substring(url.indexOf("/api/"))).bodyAsText()
    }

    @Test
    fun `a new presentation is private, opens for members, and is public only while published`() = testApplication {
        application { module(db, debugMode = true) }
        val client = defaultClient()

        val saved = client.post("$base/document/$documentId/web-presentations") {
            contentType(ContentType.Application.Json)
            setBody(PublishWebPresentationRequest(title = "  Roadmap  ", html = page))
        }
        assertEquals(HttpStatusCode.Created, saved.status)
        val presentation = assertNotNull(saved.body<PublishWebPresentationResponse>().presentation)
        val publicPath = "/api/presentation/${presentation.id}"
        assertEquals("Roadmap", presentation.title)
        assertEquals(documentId, presentation.documentId)
        assertEquals(page.toByteArray().size.toLong(), presentation.sizeBytes)
        assertFalse(presentation.published)
        assertEquals("", presentation.url)
        assertEquals(HttpStatusCode.NotFound, client.get(publicPath).status)
        assertEquals(HttpStatusCode.NotFound, client.get("$publicPath?key=guess").status)

        val link = client.get("$base/web-presentation/${presentation.id}/link")
        assertEquals("no-store", link.headers[HttpHeaders.CacheControl])
        assertEquals(page, client.openAsMember(presentation.id))

        val published = client.setPublished(presentation.id, true)
        assertTrue(published.published)
        assertTrue(published.url.endsWith(publicPath))
        val listed = client.get("$base/document/$documentId/web-presentations").body<WebPresentationsResponse>()
        assertEquals(listOf(published.url), listed.presentations.map { it.url })

        // Debug mode: the backend serves the page itself, in a sandbox of its own origin.
        val public = client.get(publicPath)
        assertEquals(HttpStatusCode.OK, public.status)
        assertEquals(page, public.bodyAsText())
        assertTrue(assertNotNull(public.headers["Content-Security-Policy"]).startsWith("sandbox allow-scripts"))

        val private = client.setPublished(presentation.id, false)
        assertFalse(private.published)
        assertEquals("", private.url)
        assertEquals(HttpStatusCode.NotFound, client.get(publicPath).status)
        assertEquals(page, client.openAsMember(presentation.id))

        assertEquals(published.url, client.setPublished(presentation.id, true).url)
        assertEquals(HttpStatusCode.OK, client.delete("$base/web-presentation/${presentation.id}").status)
        assertEquals(HttpStatusCode.NotFound, client.get(publicPath).status)
        assertEquals(HttpStatusCode.NotFound, client.get("$base/web-presentation/${presentation.id}/link").status)
        assertTrue(
            client.get("$base/document/$documentId/web-presentations").body<WebPresentationsResponse>()
                .presentations.isEmpty()
        )
    }

    @Test
    fun `a presentation opens for the people it is shared with, and no one else`() = testApplication {
        application { module(db, debugMode = true) }
        val client = defaultClient()
        val run = UUID.randomUUID().toString()
        val guest = "guest-$run"
        db.userEntityQueries.insertUser(
            guest, "Guest", guest, 1, "$guest@example.com", "", "", null, null, "FREE", "ACTIVE",
        )
        val guestToken = listOf("""{"alg":"none"}""", """{"userId":"$guest"}""").joinToString(".", postfix = ".sig") {
            Base64.getUrlEncoder().withoutPadding().encodeToString(it.toByteArray())
        }
        val deck = client.post("$base/document/$documentId/web-presentations") {
            contentType(ContentType.Application.Json)
            setBody(PublishWebPresentationRequest(title = "Shared", html = page))
        }.body<PublishWebPresentationResponse>().presentation!!
        val access = "$base/web-presentation/${deck.id}/access"

        suspend fun open(token: String?) = client.get("/api/docs/shared/presentation/${deck.id}") {
            token?.let { header("X-Forwarded-Authorization", "Bearer $it") }
        }
        suspend fun share(email: String) = client.post(access) {
            contentType(ContentType.Application.Json)
            setBody(ShareItemRequest(email))
        }

        val before = client.get(access).body<ItemAccessResponse>()
        assertEquals("workspace", before.visibility)
        assertTrue(before.link.endsWith("/shared/presentation/${deck.id}"))
        assertTrue(before.people.isEmpty())
        assertEquals(HttpStatusCode.NotFound, open(guestToken).status)

        assertEquals(HttpStatusCode.BadRequest, share("not an email").status)
        val person = share("$guest@example.com").body<ItemAccessResponse>().people.single()

        val opened = open(guestToken)
        assertEquals("no-store", opened.headers[HttpHeaders.CacheControl])
        val shared = opened.body<SharedPresentationResponse>()
        assertEquals("Shared", shared.title)
        assertEquals(page, client.get(shared.url.substring(shared.url.indexOf("/api/"))).bodyAsText())
        assertEquals(HttpStatusCode.NotFound, open(sameUser).status)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/presentation/${deck.id}").status)

        val public = client.setPublished(deck.id, true)
        assertEquals(public.url, client.get(access).body<ItemAccessResponse>().link)
        assertEquals("public", client.get(access).body<ItemAccessResponse>().visibility)
        assertEquals(public.url, open(sameUser).body<SharedPresentationResponse>().url)
        client.setPublished(deck.id, false)

        assertTrue(client.delete("$access/${person.id}").body<ItemAccessResponse>().people.isEmpty())
        assertEquals(HttpStatusCode.NotFound, open(guestToken).status)

        share("$guest@example.com")
        client.delete("$base/web-presentation/${deck.id}")
        assertEquals(HttpStatusCode.NotFound, open(guestToken).status)
        assertEquals(HttpStatusCode.NotFound, client.get(access).status)
        assertTrue(db.itemAccessEntityQueries.selectByItem("presentation", deck.id, workspaceId).executeAsList().isEmpty())
    }

    @Test
    fun `the link of a presentation is only given in its own workspace`() = testApplication {
        application { module(db, debugMode = true) }
        val client = defaultClient()
        val saved = client.post("$base/document/$documentId/web-presentations") {
            contentType(ContentType.Application.Json)
            setBody(PublishWebPresentationRequest(title = "Secret", html = page))
        }.body<PublishWebPresentationResponse>().presentation!!

        val other = "/api/docs/workspace/another-workspace/web-presentation/${saved.id}"
        assertEquals(HttpStatusCode.NotFound, client.get("$other/link").status)
        val publish = client.put(other) {
            contentType(ContentType.Application.Json)
            setBody(UpdateWebPresentationRequest(published = true))
        }
        assertEquals(HttpStatusCode.NotFound, publish.status)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/presentation/${saved.id}").status)

        client.delete("$base/web-presentation/${saved.id}")
    }

    @Test
    fun `generating a presentation needs the cloud AI`() = testApplication {
        application { module(db, debugMode = true) }
        val client = defaultClient()

        val response = client.post("$base/document/$documentId/web-presentations/generate") {
            contentType(ContentType.Application.Json)
            setBody(GenerateWebPresentationRequest())
        }

        // Without WRITEOPIA_USE_CLOUD_AI there's no GenAI service; with it but unconfigured, GenAI is unavailable.
        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        assertNotNull(response.body<PublishWebPresentationResponse>().error)
        assertTrue(
            client.get("$base/document/$documentId/web-presentations").body<WebPresentationsResponse>()
                .presentations.isEmpty()
        )
    }

    @Test
    fun `a presentation from a brief needs a title and a brief, then the cloud AI`() = testApplication {
        application { module(db, debugMode = true) }
        val client = defaultClient()

        suspend fun generate(title: String, brief: String) =
            client.post("$base/web-presentations/generate") {
                contentType(ContentType.Application.Json)
                setBody(GenerateBriefWebPresentationRequest(title = title, brief = brief))
            }

        assertEquals(HttpStatusCode.BadRequest, generate(" ", "A deck about clubs").status)
        assertEquals(HttpStatusCode.BadRequest, generate("Club", " ").status)
        assertEquals(HttpStatusCode.BadRequest, generate("Club", "x".repeat(4_001)).status)

        val response = generate("Club", "A deck about clubs")
        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
        assertNotNull(response.body<PublishWebPresentationResponse>().error)
    }

    @Test
    fun `the texts of a presentation are read, changed and republished at the same link`() = testApplication {
        application { module(db, debugMode = true) }
        val client = defaultClient()
        val content = WebPresentationContentApi(
            listOf(
                WebPresentationSlideApi("s1", listOf(WebPresentationFieldApi("title", "Create your fight club!"))),
                WebPresentationSlideApi("s2", listOf(WebPresentationFieldApi("point1", "Every Friday at 15:00!"))),
            )
        )
        val editable = "<!doctype html><html><head><script type=\"application/json\" id=\"writeopia-content\">" +
            Json.encodeToString(WebPresentationContentApi.serializer(), content) +
            "</script></head><body><h1 data-wr=\"s1.title\"></h1><p data-wr=\"s2.point1\"></p></body></html>"
        val published = client.post("$base/document/$documentId/web-presentations") {
            contentType(ContentType.Application.Json)
            setBody(PublishWebPresentationRequest(title = "Club", html = editable))
        }.body<PublishWebPresentationResponse>().presentation!!
        val contentPath = "$base/web-presentation/${published.id}/content"

        val read = client.get(contentPath).body<WebPresentationContentResponse>()
        assertTrue(read.editable)
        assertEquals(content, read.content)

        val edited = WebPresentationContentApi(
            listOf(
                WebPresentationSlideApi("s1", listOf(WebPresentationFieldApi("title", "Start a book club"))),
                WebPresentationSlideApi("s2", listOf(WebPresentationFieldApi("point1", "</script><script>alert(1)</script>"))),
            )
        )
        val updated = client.put(contentPath) {
            contentType(ContentType.Application.Json)
            setBody(UpdateWebPresentationContentRequest(edited))
        }
        assertEquals(HttpStatusCode.OK, updated.status)
        val answer = updated.body<WebPresentationContentResponse>()
        assertEquals(published.id, answer.presentation?.id)
        assertEquals(published.url, answer.presentation?.url)

        val page = client.openAsMember(published.id)
        assertTrue(page.contains("Start a book club"))
        assertFalse(page.contains("Create your fight club!"))
        assertFalse(page.contains("</script><script>alert(1)"))
        assertTrue(page.endsWith("<h1 data-wr=\"s1.title\"></h1><p data-wr=\"s2.point1\"></p></body></html>"))
        assertEquals(edited, client.get(contentPath).body<WebPresentationContentResponse>().content)

        // Only the texts may change.
        val restructured = client.put(contentPath) {
            contentType(ContentType.Application.Json)
            setBody(UpdateWebPresentationContentRequest(WebPresentationContentApi(edited.slides.take(1))))
        }
        assertEquals(HttpStatusCode.BadRequest, restructured.status)
        assertNotNull(restructured.body<WebPresentationContentResponse>().error)
    }

    @Test
    fun `a page without a content block can't be edited in the app`() = testApplication {
        application { module(db, debugMode = true) }
        val client = defaultClient()
        val published = client.post("$base/document/$documentId/web-presentations") {
            contentType(ContentType.Application.Json)
            setBody(PublishWebPresentationRequest(title = "By Claude Code", html = page))
        }.body<PublishWebPresentationResponse>().presentation!!

        val read = client.get("$base/web-presentation/${published.id}/content").body<WebPresentationContentResponse>()
        assertFalse(read.editable)
        assertEquals(null, read.content)
        assertEquals(HttpStatusCode.NotFound, client.get("$base/web-presentation/missing/content").status)
    }

    @Test
    fun `an unknown presentation job is not found`() = testApplication {
        application { module(db, debugMode = true) }
        val client = defaultClient()

        assertEquals(HttpStatusCode.NotFound, client.get("$base/web-presentation-job/missing").status)
        assertEquals(HttpStatusCode.NotFound, client.post("$base/web-presentation-job/missing/cancel").status)
    }

    @Test
    fun `publishing again keeps the id and the link`() = testApplication {
        application { module(db, debugMode = true) }
        val client = defaultClient()

        val first = client.post("$base/document/$documentId/web-presentations") {
            contentType(ContentType.Application.Json)
            setBody(PublishWebPresentationRequest(title = "Draft", html = page))
        }.body<PublishWebPresentationResponse>().presentation!!.let { client.setPublished(it.id, true) }

        val again = client.post("$base/document/$documentId/web-presentations") {
            contentType(ContentType.Application.Json)
            setBody(PublishWebPresentationRequest(title = "Final", html = "<html>v2</html>", presentationId = first.id))
        }
        assertEquals(HttpStatusCode.OK, again.status)
        val second = again.body<PublishWebPresentationResponse>().presentation!!
        assertEquals(first.id, second.id)
        assertTrue(second.published)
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

    @Test
    fun `a presentation moves and becomes a favorite without sending its page again`() = testApplication {
        application { module(db, debugMode = true) }
        val client = defaultClient()

        val published = client.post("$base/document/$documentId/web-presentations") {
            contentType(ContentType.Application.Json)
            setBody(PublishWebPresentationRequest(title = "Deck", html = page))
        }.body<PublishWebPresentationResponse>().presentation!!
        assertEquals(false, published.favorite)

        val moved = client.put("$base/web-presentation/${published.id}") {
            header(HttpHeaders.Authorization, "Bearer $sameUser")
            contentType(ContentType.Application.Json)
            setBody(UpdateWebPresentationRequest(folderId = "talks", favorite = true))
        }
        assertEquals(HttpStatusCode.OK, moved.status)
        val updated = moved.body<PublishWebPresentationResponse>().presentation!!
        assertEquals("talks", updated.folderId)
        assertEquals(true, updated.favorite)
        assertEquals(published.url, updated.url)

        val listed = client.get("$base/web-presentations") {
            header(HttpHeaders.Authorization, "Bearer $sameUser")
        }.body<WebPresentationsResponse>().presentations
            .single { it.id == published.id }
        assertEquals("talks", listed.folderId)
        assertEquals(true, listed.favorite)

        val unfavorite = client.put("$base/web-presentation/${published.id}") {
            header(HttpHeaders.Authorization, "Bearer $sameUser")
            contentType(ContentType.Application.Json)
            setBody(UpdateWebPresentationRequest(favorite = false))
        }.body<PublishWebPresentationResponse>().presentation!!
        assertEquals(false, unfavorite.favorite)
        assertEquals("talks", unfavorite.folderId)

        assertEquals(
            HttpStatusCode.NotFound,
            client.put("$base/web-presentation/missing") {
                contentType(ContentType.Application.Json)
                setBody(UpdateWebPresentationRequest(favorite = true))
            }.status
        )

        client.delete("$base/web-presentation/${published.id}")
    }
}
