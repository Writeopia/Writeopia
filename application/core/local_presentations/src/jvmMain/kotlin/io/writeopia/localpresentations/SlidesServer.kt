package io.writeopia.localpresentations

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondBytesWriter
import io.ktor.utils.io.writeStringUtf8
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.net.URI
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds

/**
 * Shows the decks to the browser of this computer, on 127.0.0.1 only: `/<token>/<deck>/` with the
 * framework's files, `deck.json` and `events`, which sends the deck again at each change. The
 * random token keeps other programs and web pages from finding a deck. Starts with the first deck.
 */
internal class SlidesServer(
    private val preferredPort: Int = PORT,
    private val token: String = UUID.randomUUID().toString(),
    private val browse: (String) -> Unit = ::browseWithTheSystem,
) : DeckViewer {

    private lateinit var decks: DeckViewer.Decks
    private var server: EmbeddedServer<*, *>? = null
    private var port: Int? = null
    private val starting = Mutex()

    override fun connect(decks: DeckViewer.Decks) {
        this.decks = decks
    }

    override suspend fun url(id: String): String = "http://$HOST:${start()}/$token/$id/"

    override fun openInBrowser(url: String) = browse(url)

    override suspend fun export(deck: Deck, image: suspend (name: String) -> ByteArray?): String =
        withContext(Dispatchers.IO) { SlidesFramework.export(deck, image) }

    fun stop() {
        server?.stop(0, 0)
        server = null
        port = null
    }

    private suspend fun start(): Int = starting.withLock {
        port ?: withContext(Dispatchers.IO) {
            try {
                listen(preferredPort)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Taken: the native app or another copy of this one.
                listen(0)
            }
        }.also { port = it }
    }

    private suspend fun listen(port: Int): Int {
        val server = embeddedServer(CIO, host = HOST, port = port) {
            intercept(ApplicationCallPipeline.Call) {
                answer(context)
                finish()
            }
        }
        server.startSuspend(wait = false)
        val listening = server.engine.resolvedConnectors().first().port
        this.server = server
        return listening
    }

    private suspend fun answer(call: ApplicationCall) {
        // A site that points its own name at 127.0.0.1 sends that name.
        if (call.request.headers[HttpHeaders.Host] !in setOf("$HOST:$port", "localhost:$port")) {
            return call.respond(HttpStatusCode.Forbidden)
        }
        if (call.request.httpMethod != HttpMethod.Get) return call.respond(HttpStatusCode.MethodNotAllowed)

        // "/token/deck/file": only names known here are answered, so no path can lead elsewhere.
        val path = call.request.path().split('/')
        val deck = if (path.size >= 4 && path[0].isEmpty() && path[1] == token) decks.deck(path[2]) else null
        val file = path.drop(3)
        when {
            deck == null -> call.respond(HttpStatusCode.NotFound)
            file == listOf("deck.json") -> call.send(deck.toJson().encodeToByteArray(), "application/json")
            file == listOf("events") -> call.follow(deck.id)
            file.size == 2 && file[0] == "assets" -> {
                // Only the images the deck has now.
                val image = deck.slides.firstNotNullOfOrNull { slide -> slide.image?.name?.takeIf { it == file[1] } }
                val data = image?.let { decks.image(deck.id, it) }
                if (data == null) {
                    call.respond(HttpStatusCode.NotFound)
                } else {
                    call.send(data, SlideImageFile.typeOf(image))
                }
            }

            file.size == 1 -> {
                val name = file[0].ifEmpty { "index.html" }
                val type = SlidesFramework.served[name] ?: return call.respond(HttpStatusCode.NotFound)
                call.send(SlidesFramework.file(name), type)
            }

            else -> call.respond(HttpStatusCode.NotFound)
        }
    }

    private suspend fun ApplicationCall.send(data: ByteArray, type: String) {
        secure()
        respondBytes(data, ContentType.parse(type))
    }

    /** Sends the deck now and at each change, until the page closes. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun ApplicationCall.follow(id: String) {
        secure()
        respondBytesWriter(ContentType.Text.EventStream) {
            decks.onShown(id)
            decks.changes(id)
                .conflate()
                .transformLatest { deck ->
                    // The JSON has no line breaks: those of the texts are escaped.
                    emit("event: deck\ndata: ${deck.toJson()}\n\n")
                    // Nothing else tells that the page was closed.
                    while (true) {
                        delay(STILL_THERE)
                        emit(":\n\n")
                    }
                }
                .collect { event ->
                    writeStringUtf8(event)
                    flush()
                }
        }
    }

    /** The page may load its own files and nothing else. */
    private fun ApplicationCall.secure() {
        response.header(HttpHeaders.CacheControl, "no-store")
        response.header("Content-Security-Policy", CONTENT_SECURITY)
        response.header("Cross-Origin-Resource-Policy", "same-origin")
        response.header("Referrer-Policy", "no-referrer")
        response.header("X-Content-Type-Options", "nosniff")
    }

    private companion object {
        const val HOST = "127.0.0.1"

        /** The same as the native Mac app; another one when it is taken. */
        const val PORT = 47616
        val STILL_THERE = 15.seconds
        const val CONTENT_SECURITY = "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; " +
            "img-src 'self' data:; base-uri 'none'; form-action 'none'; frame-ancestors 'none'"
    }
}

private fun browseWithTheSystem(url: String) {
    val desktop = if (Desktop.isDesktopSupported()) Desktop.getDesktop() else null
    if (desktop?.isSupported(Desktop.Action.BROWSE) == true) {
        desktop.browse(URI(url))
    } else {
        // Some Linux desktops, which Java doesn't know.
        ProcessBuilder("xdg-open", url).start()
    }
}
