package io.writeopia.api.renderer

import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.contentLength
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.utils.io.readRemaining
import io.writeopia.backend.models.render.RenderRequest
import kotlinx.io.readByteArray
import kotlinx.serialization.json.Json

/**
 * The renderer: loads pages written by an AI in a headless Chromium and answers what they do, for
 * the documents service to check a presentation before publishing it. It holds no credentials
 * and reaches no database; Cloud Run lets only the documents service call it (IAM invoker).
 */
fun main() {
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080

    embeddedServer(CIO, port = port, host = "0.0.0.0", module = { module() }).start(wait = true)
}

private val json = Json { ignoreUnknownKeys = true }

fun Application.module(renderer: PageRenderer = PageRenderer()) {
    install(ContentNegotiation) { json(json) }
    monitor.subscribe(ApplicationStopped) { renderer.close() }

    routing {
        get("/health") {
            call.respondText("OK", status = HttpStatusCode.OK)
        }

        post("/render") {
            // The JSON escapes the page, so it may be longer than the page itself.
            if ((call.request.contentLength() ?: 0) > MAX_BODY_BYTES) {
                call.respond(HttpStatusCode.PayloadTooLarge, "The page is too large.")
                return@post
            }
            val body = call.receiveChannel().readRemaining(MAX_BODY_BYTES + 1).readByteArray()
            if (body.size > MAX_BODY_BYTES) {
                call.respond(HttpStatusCode.PayloadTooLarge, "The page is too large.")
                return@post
            }
            val request = try {
                json.decodeFromString(RenderRequest.serializer(), body.decodeToString())
            } catch (e: Exception) {
                call.respond(HttpStatusCode.BadRequest, "Invalid request.")
                return@post
            }
            call.respond(renderer.render(request))
        }
    }
}

const val MAX_BODY_BYTES = 8L * 1024 * 1024
