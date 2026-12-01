package io.writeopia.api.documents.webpresentation

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.contentLength
import io.ktor.server.request.receive
import io.ktor.server.request.receiveChannel
import io.ktor.utils.io.readRemaining
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Routing
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.writeopia.sdk.serialization.request.UpdateWebPresentationRequest
import io.writeopia.sdk.serialization.request.GenerateWebPresentationRequest
import io.writeopia.api.documents.documents.repository.getDocumentWithContentById
import io.writeopia.api.genai.service.GenAiService
import io.writeopia.api.core.auth.utils.requirePremiumUserId
import io.writeopia.api.core.workspaces.utils.runIfMember
import io.writeopia.app.endpoints.EndPoints
import io.writeopia.backend.models.WebPresentationStorage
import io.writeopia.connection.logger
import io.writeopia.sdk.serialization.request.PublishWebPresentationRequest
import io.writeopia.sdk.serialization.response.PublishWebPresentationResponse
import io.writeopia.sdk.serialization.response.WebPresentationsResponse
import io.writeopia.sdk.serialization.json.writeopiaJson
import io.writeopia.sql.WriteopiaDbBackend
import kotlinx.io.readByteArray

/**
 * Presentations written as web pages and published: Claude Code writes the page from a document,
 * the app sends it here, the page goes to the public bucket and anyone with the link opens it.
 * Premium, like the rest of the documents API: the pages cost storage and traffic.
 */
fun Routing.webPresentationsRoute(
    writeopiaDb: WriteopiaDbBackend,
    storage: WebPresentationStorage,
    debug: Boolean = false,
    genAiService: GenAiService? = null,
) {
    val service = WebPresentationsService(
        writeopiaDb,
        storage,
        isWorkspaceClosed = { workspaceId -> writeopiaDb.isWorkspaceClosed(workspaceId, debug) },
    )

    // Public: the stable link of a presentation, which sends the browser to its page.
    get("/${EndPoints.publicWebPresentation()}") {
        val id = call.pathParameters["presentationId"].orEmpty()
        val presentation = writeopiaDb.publicWebPresentation(id)
        if (presentation == null) {
            call.respond(HttpStatusCode.NotFound, "Presentation not found or not published")
            return@get
        }

        val page = storage.page(id)
        if (page != null) {
            // Debug mode: the page comes from this origin, so the browser runs it in a sandbox of
            // its own origin, away from the cookies of this one.
            call.response.header("Content-Security-Policy", SANDBOX)
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respondBytes(page, ContentType.Text.Html.withParameter("charset", "utf-8"))
        } else {
            call.response.header(HttpHeaders.CacheControl, "public, max-age=60")
            call.respondRedirect(presentation.url, permanent = false)
        }
    }

    post("/${EndPoints.documentWebPresentations()}") {
        val userId = call.requirePremiumUserId(writeopiaDb, debug) ?: return@post
        val workspaceId = call.pathParameters["workspaceId"].orEmpty()
        val documentId = call.pathParameters["documentId"].orEmpty()

        runIfMember(userId, workspaceId, writeopiaDb, debug) {
            // The JSON escapes the page, so it may be a little longer than the page itself.
            val limit = WebPresentationsService.MAX_HTML_BYTES * 2L
            val tooLarge = suspend {
                call.respond(
                    HttpStatusCode.PayloadTooLarge,
                    PublishWebPresentationResponse(error = "The page is too large.")
                )
            }
            // A declared length is refused before reading; one without (chunked) is read only up
            // to the limit, so the body is never held whole when it is larger.
            if ((call.request.contentLength() ?: 0) > limit) {
                tooLarge()
                return@runIfMember
            }
            val body = call.receiveChannel().readRemaining(limit + 1).readByteArray()
            if (body.size > limit) {
                tooLarge()
                return@runIfMember
            }

            val request = try {
                writeopiaJson.decodeFromString(PublishWebPresentationRequest.serializer(), body.decodeToString())
            } catch (e: Exception) {
                call.respond(HttpStatusCode.BadRequest, PublishWebPresentationResponse(error = "Invalid request."))
                return@runIfMember
            }

            val result = try {
                service.publish(
                    workspaceId = workspaceId,
                    documentId = documentId,
                    userId = userId,
                    title = request.title,
                    html = request.html,
                    presentationId = request.presentationId,
                    folderId = request.folderId,
                )
            } catch (e: Exception) {
                logger.error("Publishing a web presentation of document $documentId failed", e)
                call.respond(
                    HttpStatusCode.InternalServerError,
                    PublishWebPresentationResponse(error = "The presentation could not be published.")
                )
                return@runIfMember
            }

            when (result) {
                is WebPresentationsService.Result.Published -> call.respond(
                    if (request.presentationId.isNullOrBlank()) HttpStatusCode.Created else HttpStatusCode.OK,
                    PublishWebPresentationResponse(presentation = result.presentation.toApi())
                )

                is WebPresentationsService.Result.Invalid -> call.respond(
                    HttpStatusCode.BadRequest,
                    PublishWebPresentationResponse(error = result.message)
                )

                is WebPresentationsService.Result.TooLarge -> call.respond(
                    HttpStatusCode.PayloadTooLarge,
                    PublishWebPresentationResponse(error = result.message)
                )

                WebPresentationsService.Result.NotFound -> call.respond(
                    HttpStatusCode.NotFound,
                    PublishWebPresentationResponse(error = "No presentation with the id ${request.presentationId} in this workspace.")
                )
            }
        }
    }

    // The presentation button of the editor: the cloud AI writes the deck, which is published at once.
    post("/${EndPoints.generateWebPresentation()}") {
        val userId = call.requirePremiumUserId(writeopiaDb, debug) ?: return@post
        val workspaceId = call.pathParameters["workspaceId"].orEmpty()
        val documentId = call.pathParameters["documentId"].orEmpty()

        runIfMember(userId, workspaceId, writeopiaDb, debug) {
            val request = try {
                call.receive<GenerateWebPresentationRequest>()
            } catch (e: Exception) {
                call.respond(HttpStatusCode.BadRequest, PublishWebPresentationResponse(error = "Invalid request."))
                return@runIfMember
            }
            if (genAiService == null || !genAiService.isAvailable()) {
                call.respond(
                    HttpStatusCode.ServiceUnavailable,
                    PublishWebPresentationResponse(error = "The cloud AI is not available right now.")
                )
                return@runIfMember
            }

            val generator = WebPresentationGenerator(
                service = service,
                document = { id, workspace -> writeopiaDb.getDocumentWithContentById(id, workspace) },
                generate = { prompt, model -> genAiService.generate(prompt, model) },
            )
            val result = try {
                generator.generate(workspaceId, documentId, userId, request.folderId, request.model)
            } catch (e: Exception) {
                logger.error("Generating a web presentation of document $documentId failed", e)
                WebPresentationGenerator.Result.Error(e.message.orEmpty())
            }

            when (result) {
                is WebPresentationGenerator.Result.Published -> call.respond(
                    HttpStatusCode.Created,
                    PublishWebPresentationResponse(presentation = result.presentation.toApi())
                )

                is WebPresentationGenerator.Result.NotFound -> call.respond(
                    HttpStatusCode.NotFound,
                    PublishWebPresentationResponse(error = result.message)
                )

                is WebPresentationGenerator.Result.Invalid -> call.respond(
                    HttpStatusCode.BadRequest,
                    PublishWebPresentationResponse(error = result.message)
                )

                is WebPresentationGenerator.Result.Error -> {
                    // The detail (the AI's message) stays in the logs.
                    logger.error("Web presentation of document $documentId failed: ${result.message}")
                    call.respond(
                        HttpStatusCode.InternalServerError,
                        PublishWebPresentationResponse(error = "The AI could not make the presentation. Please try again.")
                    )
                }
            }
        }
    }

    get("/${EndPoints.documentWebPresentations()}") {
        val userId = call.requirePremiumUserId(writeopiaDb, debug) ?: return@get
        val workspaceId = call.pathParameters["workspaceId"].orEmpty()
        val documentId = call.pathParameters["documentId"].orEmpty()

        runIfMember(userId, workspaceId, writeopiaDb, debug) {
            val favorites = service.favorites(userId, workspaceId)
            call.respond(
                HttpStatusCode.OK,
                WebPresentationsResponse(service.list(workspaceId, documentId).map { it.toApi(it.id in favorites) })
            )
        }
    }

    get("/${EndPoints.workspaceWebPresentations()}") {
        val userId = call.requirePremiumUserId(writeopiaDb, debug) ?: return@get
        val workspaceId = call.pathParameters["workspaceId"].orEmpty()

        runIfMember(userId, workspaceId, writeopiaDb, debug) {
            val favorites = service.favorites(userId, workspaceId)
            call.respond(
                HttpStatusCode.OK,
                WebPresentationsResponse(service.listWorkspace(workspaceId).map { it.toApi(it.id in favorites) })
            )
        }
    }

    put("/${EndPoints.webPresentation()}") {
        val userId = call.requirePremiumUserId(writeopiaDb, debug) ?: return@put
        val workspaceId = call.pathParameters["workspaceId"].orEmpty()
        val presentationId = call.pathParameters["presentationId"].orEmpty()

        runIfMember(userId, workspaceId, writeopiaDb, debug) {
            val request = try {
                call.receive<UpdateWebPresentationRequest>()
            } catch (e: Exception) {
                call.respond(HttpStatusCode.BadRequest, PublishWebPresentationResponse(error = "Invalid request."))
                return@runIfMember
            }
            val updated = service.update(workspaceId, presentationId, userId, request.folderId, request.favorite)
            if (updated == null) {
                call.respond(
                    HttpStatusCode.NotFound,
                    PublishWebPresentationResponse(error = "No presentation with the id $presentationId in this workspace.")
                )
            } else {
                val favorite = presentationId in service.favorites(userId, workspaceId)
                call.respond(HttpStatusCode.OK, PublishWebPresentationResponse(presentation = updated.toApi(favorite)))
            }
        }
    }

    delete("/${EndPoints.webPresentation()}") {
        val userId = call.requirePremiumUserId(writeopiaDb, debug) ?: return@delete
        val workspaceId = call.pathParameters["workspaceId"].orEmpty()
        val presentationId = call.pathParameters["presentationId"].orEmpty()

        runIfMember(userId, workspaceId, writeopiaDb, debug) {
            if (service.unpublish(workspaceId, presentationId)) {
                call.respond(HttpStatusCode.OK)
            } else {
                call.respond(HttpStatusCode.NotFound, "Presentation not found")
            }
        }
    }
}

/** Scripts, links and forms work; the page gets an origin of its own (no cookies, no storage of ours). */
private const val SANDBOX =
    "sandbox allow-scripts allow-popups allow-popups-to-escape-sandbox allow-forms allow-modals allow-downloads"
