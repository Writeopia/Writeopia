package io.writeopia.core.presentations

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.writeopia.core.presentations.api.WebPresentation
import io.writeopia.core.presentations.api.WebPresentationsApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WebPresentationsRepositoryTest {

    private var online = true
    private var remote = mutableListOf(
        Remote("p1", "root", false),
        Remote("p2", "talks", true),
    )
    private val requests = mutableListOf<String>()

    private data class Remote(
        val id: String,
        var folderId: String,
        var favorite: Boolean,
        var published: Boolean = true
    )

    private fun json(remote: Remote) =
        """{"id":"${remote.id}","documentId":"d","folderId":"${remote.folderId}","title":"${remote.id}",""" +
            """"url":"${if (remote.published) "https://slides.test/${remote.id}" else ""}","sizeBytes":1,"createdAt":1,"updatedAt":2,"favorite":${remote.favorite}}"""

    private val api = WebPresentationsApi(
        HttpClient(
            MockEngine { request ->
                if (!online) return@MockEngine respondError(HttpStatusCode.ServiceUnavailable)
                val body = (request.body as? TextContent)?.text.orEmpty()
                requests.add("${request.method.value} ${request.url.encodedPath} $body".trim())
                val headers = headersOf(HttpHeaders.ContentType, "application/json")
                when (request.method) {
                    HttpMethod.Get -> respond(
                        """{"presentations":[${remote.joinToString(",") {
                            json(it)
                        }}]}""",
                        HttpStatusCode.OK,
                        headers
                    )
                    HttpMethod.Put -> {
                        val id = request.url.encodedPath.substringAfterLast("/")
                        val target = remote.firstOrNull { it.id == id }
                            ?: return@MockEngine respond("", HttpStatusCode.NotFound)
                        Regex("\"folderId\":\"([^\"]+)\"").find(body)?.let { target.folderId = it.groupValues[1] }
                        Regex("\"favorite\":(true|false)").find(body)?.let { target.favorite = it.groupValues[1] == "true" }
                        Regex("\"published\":(true|false)").find(body)?.let { target.published = it.groupValues[1] == "true" }
                        respond("""{"presentation":${json(target)}}""", HttpStatusCode.OK, headers)
                    }
                    HttpMethod.Delete -> {
                        remote.removeAll { it.id == request.url.encodedPath.substringAfterLast("/") }
                        respond("", HttpStatusCode.OK)
                    }
                    else -> respond("", HttpStatusCode.BadRequest)
                }
            }
        ),
        "https://api.test"
    )

    private val dao = InMemoryWebPresentationDao()
    private val repository = WebPresentationsRepository(dao, api)

    private suspend fun cards() = repository.listen("w1").first().associate { it.id to (it.parentId to it.favorite) }

    @Test
    fun `a sync keeps a local copy of every card`() = runTest {
        assertTrue(repository.sync("w1"))

        assertEquals(mapOf("p1" to ("root" to false), "p2" to ("talks" to true)), cards())
        assertEquals("https://slides.test/p1", repository.listen("w1").first().first { it.id == "p1" }.url)
    }

    @Test
    fun `the cards stay offline, and moves and favorites made offline are sent later`() = runTest {
        repository.sync("w1")
        online = false

        repository.move(listOf("p1"), "talks", "w1")
        repository.setFavorite(listOf("p1"), true, "w1")
        assertEquals(false, repository.sync("w1"))
        assertEquals("talks" to true, cards()["p1"])

        online = true
        assertTrue(repository.sync("w1"))

        assertTrue(requests.any { it.startsWith("PUT /api/docs/workspace/w1/web-presentation/p1") && "talks" in it && "true" in it })
        assertEquals(Remote("p1", "talks", true), remote.first { it.id == "p1" })
        assertEquals("talks" to true, cards()["p1"])
        // Sent once: nothing pending any more.
        requests.clear()
        repository.sync("w1")
        assertTrue(requests.none { it.startsWith("PUT") })
    }

    @Test
    fun `a presentation a job just published is kept, with no sync and a pending move kept`() = runTest {
        online = false
        val made =
            WebPresentation(id = "p9", documentId = "", title = "Sky", url = "https://slides.test/p9", updatedAt = 3, folderId = "talks")

        repository.keep(made, "w1")
        assertEquals("talks" to false, cards()["p9"])
        assertEquals("https://slides.test/p9", repository.listen("w1").first().first { it.id == "p9" }.url)

        repository.move(listOf("p9"), "root", "w1")
        repository.keep(made, "w1")
        assertEquals("root" to false, cards()["p9"])
    }

    @Test
    fun `a presentation deleted elsewhere leaves the menu`() = runTest {
        repository.sync("w1")
        remote.removeAll { it.id == "p2" }

        repository.sync("w1")

        assertEquals(setOf("p1"), cards().keys)
    }

    @Test
    fun `deleting needs the backend`() = runTest {
        repository.sync("w1")
        online = false

        assertTrue(repository.delete(setOf("p1"), "w1").isFailure)
        assertEquals(setOf("p1", "p2"), cards().keys)

        online = true
        assertTrue(repository.delete(setOf("p1"), "w1").isSuccess)
        assertEquals(setOf("p2"), cards().keys)
        assertTrue(remote.none { it.id == "p1" })
    }

    @Test
    fun `unpublishing takes the public link off the card, publishing puts it back`() = runTest {
        suspend fun url() = repository.listen("w1").first().first { it.id == "p1" }.url
        repository.sync("w1")

        assertTrue(repository.setPublished("p1", false, "w1").isSuccess)
        assertEquals("", url())

        assertTrue(repository.setPublished("p1", true, "w1").isSuccess)
        assertEquals("https://slides.test/p1", url())

        online = false
        assertTrue(repository.setPublished("p1", false, "w1").isFailure)
        assertEquals("https://slides.test/p1", url())
    }
}
