package io.writeopia.api.renderer

import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import io.writeopia.backend.models.render.RenderRequest
import io.writeopia.backend.models.render.RenderResponse
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RenderRoutingTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `renders a page sent as JSON`() = testApplication {
        application { module(PageRenderer(settleMs = 100, stepMs = 100)) }

        assertEquals(HttpStatusCode.OK, client.get("/health").status)

        val response = client.post("/render") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(RenderRequest.serializer(), RenderRequest(html = "<h1>Hello</h1>", steps = 0)))
        }

        assertEquals(HttpStatusCode.OK, response.status)
        val body = json.decodeFromString(RenderResponse.serializer(), response.bodyAsText())
        assertEquals(1, body.shots.size)
        assertTrue(body.shots.single().visible)
    }

    @Test
    fun `refuses what isn't a request and what is too large`() = testApplication {
        application { module(PageRenderer()) }

        val invalid = client.post("/render") {
            contentType(ContentType.Application.Json)
            setBody("not json")
        }
        assertEquals(HttpStatusCode.BadRequest, invalid.status)

        val large = client.post("/render") {
            contentType(ContentType.Application.Json)
            setBody("x".repeat((MAX_BODY_BYTES + 10).toInt()))
        }
        assertEquals(HttpStatusCode.PayloadTooLarge, large.status)
    }
}
