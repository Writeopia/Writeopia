package io.writeopia.localpresentations

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondBytesWriter
import io.ktor.utils.io.writeStringUtf8
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/** What the server shows. */
internal interface ShownDecks {
    fun deck(id: String): Deck?

    /** The deck now and at each change, while it exists. */
    fun changes(id: String): Flow<Deck>

    fun asset(id: String, name: String): ByteArray?

    /** A page has loaded the deck and started to follow it. */
    fun onShown(id: String)
}

/**
 * Shows the decks to the browsers of this computer, on 127.0.0.1 only: `/<token>/<deck>/` with the
 * framework's files, `deck.json` and `events`, which sends the deck again at each change. The
 * random token keeps other programs and web pages from finding a deck.
 */
internal class SlidesServer(
    private val decks: ShownDecks,
    private val preferredPort: Int = PORT,
    val token: String = UUID.randomUUID().toString(),
) {
    private val starting = Mutex()
    private var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null

    @Volatile
    private var port: Int = 0

    /** Where the browser finds the deck; starts the server the first time. */
    suspend fun url(deck: String): String {
        starting.withLock { if (server == null) start() }
        return "http://$HOST:$port/$token/$deck/"
    }

    suspend fun stop() = starting.withLock {
        server?.stop(gracePeriodMillis = 0, timeoutMillis = 500)
        server = null
    }

    private suspend fun start() {
        // Another port when that one is taken (another copy of the app).
        val started = try {
            listen(preferredPort)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            listen(0)
        }
        port = started.engine.resolvedConnectors().first().port
        server = started
    }

    private suspend fun listen(port: Int): EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration> {
        val server = embeddedServer(CIO, host = HOST, port = port) {
            intercept(ApplicationCallPipeline.Call) {
                answer(context)
                finish()
            }
        }
        return server.startSuspend(wait = false)
    }

    private suspend fun answer(call: ApplicationCall) {
        // A site that points its own name at 127.0.0.1 sends that name.
        if (call.request.headers[HttpHeaders.Host] !in setOf("$HOST:$port", "localhost:$port")) {
            return call.respond(HttpStatusCode.Forbidden)
        }
        if (call.request.httpMethod != HttpMethod.Get) return call.respond(HttpStatusCode.MethodNotAllowed)

        // "/token/deck/file": only names known here are answered, so no path can lead elsewhere.
        val path = call.request.path().split('/')
        val deck = path.takeIf { it.size >= 4 && it[0].isEmpty() && it[1] == token }?.let { decks.deck(it[2]) }
            ?: return call.respond(HttpStatusCode.NotFound)

        if (path.size == 5 && path[3] == "assets") {
            // Only the images the deck has now.
            val image = deck.slides.firstNotNullOfOrNull { slide -> slide.image?.takeIf { it.name == path[4] } }
            val data = image?.let { decks.asset(deck.id, it.name) } ?: return call.respond(HttpStatusCode.NotFound)
            return call.ok(data, SlideImageFile.type(image.name))
        }
        if (path.size != 4) return call.respond(HttpStatusCode.NotFound)

        when (val name = path[3].ifEmpty { "index.html" }) {
            "deck.json" -> call.ok(PresentationJson.encodeToString(deck).encodeToByteArray(), "application/json")

            "events" -> follow(deck.id, call)

            else -> {
                val type = SlidesFramework.served[name] ?: return call.respond(HttpStatusCode.NotFound)
                call.ok(SlidesFramework.read(name), type)
            }
        }
    }

    private suspend fun follow(id: String, call: ApplicationCall) {
        call.addHeaders()
        call.respondBytesWriter(ContentType.Text.EventStream) {
            decks.onShown(id)
            decks.changes(id).collectLatest { deck ->
                // The JSON has no line breaks: those of the texts are escaped.
                writeStringUtf8("event: deck\ndata: ${PresentationJson.encodeToString(deck)}\n\n")
                flush()
                // A page that was closed is only noticed when writing to it.
                while (true) {
                    delay(KEEP_ALIVE_MS)
                    writeStringUtf8(": still here\n\n")
                    flush()
                }
            }
        }
    }

    private suspend fun ApplicationCall.ok(body: ByteArray, type: String) {
        addHeaders()
        respondBytes(body, ContentType.parse(type))
    }

    /** The page may load its own files and nothing else. */
    private fun ApplicationCall.addHeaders() {
        response.header(HttpHeaders.CacheControl, "no-store")
        response.header(
            "Content-Security-Policy",
            "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; img-src 'self' data:; " +
                "base-uri 'none'; form-action 'none'; frame-ancestors 'none'"
        )
        response.header("Cross-Origin-Resource-Policy", "same-origin")
        response.header("Referrer-Policy", "no-referrer")
        response.header("X-Content-Type-Options", "nosniff")
    }

    companion object {
        const val PORT = 47616
        private const val HOST = "127.0.0.1"
        private const val KEEP_ALIVE_MS = 15_000L
    }
}
