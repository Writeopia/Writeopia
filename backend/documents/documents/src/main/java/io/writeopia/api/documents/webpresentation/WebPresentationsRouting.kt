package io.writeopia.api.documents.webpresentation

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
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
import io.writeopia.sdk.serialization.request.EditWebPresentationSlidesRequest
import io.writeopia.api.documents.webpresentation.generation.SlideChanges
import io.writeopia.sdk.serialization.request.GenerateWebPresentationRequest
import io.writeopia.sdk.serialization.request.GenerateBriefWebPresentationRequest
import io.writeopia.sdk.serialization.request.UpdateWebPresentationContentRequest
import io.writeopia.sdk.serialization.response.WebPresentationContentResponse
import io.writeopia.api.documents.webpresentation.generation.HttpPageRenderer
import io.writeopia.sdk.serialization.response.WebPresentationApi
import io.writeopia.sdk.serialization.response.WebPresentationJobApi
import io.writeopia.api.documents.documents.repository.getDocumentWithContentById
import io.writeopia.api.genai.service.GenAiService
import io.writeopia.api.core.auth.utils.requirePremiumUserId
import io.writeopia.api.core.workspaces.utils.runIfMember
import io.writeopia.app.endpoints.EndPoints
import io.writeopia.backend.models.WebPresentationStorage
import io.writeopia.connection.logger
import io.writeopia.sdk.serialization.request.PublishWebPresentationRequest
import io.writeopia.sdk.serialization.response.PublishWebPresentationResponse
import io.writeopia.sdk.serialization.response.WebPresentationLinkResponse
import io.writeopia.sdk.serialization.response.WebPresentationsResponse
import io.writeopia.sdk.serialization.json.writeopiaJson
import io.writeopia.sql.WriteopiaDbBackend
import kotlinx.coroutines.CancellationException
import kotlinx.io.readByteArray

/**
 * Presentations written as web pages: Claude Code writes the page from a document,
 * the app sends it here, the page is private to the workspace, and once published anyone with the link opens it.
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
        // Debug mode: the temporary link of a private presentation comes here, with its key.
        val temporaryPage = call.request.queryParameters["key"]?.let { key -> storage.temporaryPage(id, key) }
        if (temporaryPage != null) {
            call.respondSandboxedPage(temporaryPage)
            return@get
        }

        val presentation = writeopiaDb.publicWebPresentation(id)
        if (presentation == null) {
            call.respond(HttpStatusCode.NotFound, "Presentation not found or not published")
            return@get
        }

        val page = storage.publicPage(id)
        if (page != null) {
            call.respondSandboxedPage(page)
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
                    PublishWebPresentationResponse(error = "The presentation could not be saved.")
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

    // The Presentation button of the editor: the cloud AI makes the page in the background
    // (WebPresentationGenerator); the app follows the job until the page is published.
    val jobs = genAiService?.takeIf { it.isAvailable() }?.let { genAi ->
        val renderer = HttpPageRenderer.fromEnvironment(debug)
        // Every call's tokens are recorded, so the cost shows with the other AI features.
        val ai = { userId: String ->
            GenAiPresentationAi(genAi) { usage -> writeopiaDb.recordPresentationUsage(userId, usage, System.currentTimeMillis()) }
        }
        val document: suspend (String, String) -> io.writeopia.sdk.models.document.Document? =
            { id, workspace -> writeopiaDb.getDocumentWithContentById(id, workspace) }
        WebPresentationJobs(
            db = writeopiaDb,
            generator = { userId ->
                WebPresentationGenerator(service = service, document = document, ai = ai(userId), renderer = renderer)
            },
            slideEditor = { userId ->
                WebPresentationSlideEditor(
                    db = writeopiaDb,
                    storage = storage,
                    service = service,
                    document = document,
                    ai = ai(userId),
                    renderer = renderer,
                )
            },
        )
    }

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
            if (jobs == null) {
                call.respond(
                    HttpStatusCode.ServiceUnavailable,
                    PublishWebPresentationResponse(error = "The cloud AI is not available right now.")
                )
                return@runIfMember
            }
            // Told at once, rather than after the job starts. An id shaped like a brief's job key
            // would make its job read as having no document.
            if (WebPresentationJobs.isBriefKey(documentId) ||
                writeopiaDb.getDocumentWithContentById(documentId, workspaceId) == null
            ) {
                call.respond(
                    HttpStatusCode.NotFound,
                    PublishWebPresentationResponse(error = "The document was not found on the server. Sync it and try again.")
                )
                return@runIfMember
            }

            when (val started = jobs.start(workspaceId, documentId, userId, request.folderId)) {
                is WebPresentationJobs.Start.Started ->
                    call.respond(HttpStatusCode.Accepted, started.job.toApi(presentation = null))

                WebPresentationJobs.Start.LimitReached -> call.respond(
                    HttpStatusCode.TooManyRequests,
                    PublishWebPresentationResponse(error = WebPresentationJobs.LIMIT_REACHED)
                )

                WebPresentationJobs.Start.Busy -> call.respond(
                    HttpStatusCode.Conflict,
                    PublishWebPresentationResponse(error = WebPresentationJobs.BUSY)
                )
            }
        }
    }

    // The presentation assistant of the "+" menu: a presentation made from the brief its interview
    // wrote, with no document, in the folder the person was in.
    post("/${EndPoints.generateBriefWebPresentation()}") {
        val userId = call.requirePremiumUserId(writeopiaDb, debug) ?: return@post
        val workspaceId = call.pathParameters["workspaceId"].orEmpty()

        runIfMember(userId, workspaceId, writeopiaDb, debug) {
            val request = try {
                call.receive<GenerateBriefWebPresentationRequest>()
            } catch (e: Exception) {
                call.respond(HttpStatusCode.BadRequest, PublishWebPresentationResponse(error = "Invalid request."))
                return@runIfMember
            }
            val title = request.title.trim()
            val brief = request.brief.trim()
            val invalid = when {
                title.isEmpty() -> "The title is required."
                title.length > MAX_BRIEF_TITLE_LENGTH -> "The title is longer than $MAX_BRIEF_TITLE_LENGTH characters."
                brief.isEmpty() -> "The brief is required."
                brief.length > MAX_BRIEF_LENGTH -> "The brief is longer than $MAX_BRIEF_LENGTH characters."
                else -> null
            }
            if (invalid != null) {
                call.respond(HttpStatusCode.BadRequest, PublishWebPresentationResponse(error = invalid))
                return@runIfMember
            }
            if (jobs == null) {
                call.respond(
                    HttpStatusCode.ServiceUnavailable,
                    PublishWebPresentationResponse(error = "The cloud AI is not available right now.")
                )
                return@runIfMember
            }

            when (val started = jobs.startFromBrief(workspaceId, userId, title, brief, request.folderId)) {
                is WebPresentationJobs.Start.Started ->
                    call.respond(HttpStatusCode.Accepted, started.job.toApi(presentation = null))

                WebPresentationJobs.Start.LimitReached -> call.respond(
                    HttpStatusCode.TooManyRequests,
                    PublishWebPresentationResponse(error = WebPresentationJobs.LIMIT_REACHED)
                )

                WebPresentationJobs.Start.Busy -> call.respond(
                    HttpStatusCode.Conflict,
                    PublishWebPresentationResponse(error = WebPresentationJobs.BUSY)
                )
            }
        }
    }

    // "Update" on the edit screen with slides added or removed: the cloud AI changes the page in the
    // background, and the backend checks it has exactly those slides (WebPresentationSlideEditor).
    post("/${EndPoints.webPresentationSlides()}") {
        val userId = call.requirePremiumUserId(writeopiaDb, debug) ?: return@post
        val workspaceId = call.pathParameters["workspaceId"].orEmpty()
        val presentationId = call.pathParameters["presentationId"].orEmpty()

        runIfMember(userId, workspaceId, writeopiaDb, debug) {
            val request = try {
                call.receive<EditWebPresentationSlidesRequest>()
            } catch (e: Exception) {
                call.respond(HttpStatusCode.BadRequest, PublishWebPresentationResponse(error = "Invalid request."))
                return@runIfMember
            }
            if (jobs == null) {
                call.respond(
                    HttpStatusCode.ServiceUnavailable,
                    PublishWebPresentationResponse(error = "The cloud AI is not available right now.")
                )
                return@runIfMember
            }
            val notFound = suspend {
                call.respond(
                    HttpStatusCode.NotFound,
                    PublishWebPresentationResponse(error = "No presentation with the id $presentationId in this workspace.")
                )
            }
            val presentation = writeopiaDb.webPresentation(presentationId, workspaceId)
            val content = service.content(workspaceId, presentationId)
            if (presentation == null || content !is WebPresentationsService.Content.Found) {
                notFound()
                return@runIfMember
            }
            // Told at once, rather than after the job starts.
            val refusal = content.content?.let { original ->
                (SlideChanges.plan(original, request.slides) as? SlideChanges.Planned.Refused)?.message
            } ?: "This presentation can't be edited in the app.".takeIf { content.content == null }
            if (refusal != null) {
                call.respond(HttpStatusCode.BadRequest, PublishWebPresentationResponse(error = refusal))
                return@runIfMember
            }

            when (val started = jobs.startSlideChange(presentation, userId, request.slides)) {
                is WebPresentationJobs.Start.Started ->
                    call.respond(HttpStatusCode.Accepted, started.job.toApi(presentation = null))

                WebPresentationJobs.Start.LimitReached -> call.respond(
                    HttpStatusCode.TooManyRequests,
                    PublishWebPresentationResponse(error = WebPresentationJobs.EDIT_LIMIT_REACHED)
                )

                WebPresentationJobs.Start.Busy -> call.respond(
                    HttpStatusCode.Conflict,
                    PublishWebPresentationResponse(error = WebPresentationJobs.BUSY)
                )
            }
        }
    }

    get("/${EndPoints.webPresentationJob()}") {
        val userId = call.requirePremiumUserId(writeopiaDb, debug) ?: return@get
        val workspaceId = call.pathParameters["workspaceId"].orEmpty()
        val jobId = call.pathParameters["jobId"].orEmpty()

        runIfMember(userId, workspaceId, writeopiaDb, debug) {
            val job = jobs?.job(jobId, workspaceId)
            if (job == null) {
                call.respond(HttpStatusCode.NotFound, PublishWebPresentationResponse(error = "No such presentation job."))
                return@runIfMember
            }
            val presentation = job.presentationId?.let { id -> writeopiaDb.webPresentation(id, workspaceId) }
                ?.let { row -> row.toApi(row.id in service.favorites(userId, workspaceId)) }
            call.respond(HttpStatusCode.OK, job.toApi(presentation))
        }
    }

    post("/${EndPoints.cancelWebPresentationJob()}") {
        val userId = call.requirePremiumUserId(writeopiaDb, debug) ?: return@post
        val workspaceId = call.pathParameters["workspaceId"].orEmpty()
        val jobId = call.pathParameters["jobId"].orEmpty()

        runIfMember(userId, workspaceId, writeopiaDb, debug) {
            // Only its author stops a job; another person's reads as missing.
            val job = jobs?.cancel(jobId, workspaceId, userId)
            if (job == null) {
                call.respond(HttpStatusCode.NotFound, PublishWebPresentationResponse(error = "No such presentation job."))
                return@runIfMember
            }
            val presentation = job.presentationId?.let { id -> writeopiaDb.webPresentation(id, workspaceId) }
                ?.let { row -> row.toApi(row.id in service.favorites(userId, workspaceId)) }
            call.respond(HttpStatusCode.OK, job.toApi(presentation))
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

    get("/${EndPoints.webPresentationLink()}") {
        val userId = call.requirePremiumUserId(writeopiaDb, debug) ?: return@get
        val workspaceId = call.pathParameters["workspaceId"].orEmpty()
        val presentationId = call.pathParameters["presentationId"].orEmpty()

        runIfMember(userId, workspaceId, writeopiaDb, debug) {
            val url = service.link(workspaceId, presentationId)
            // The link of a private presentation opens it for whoever has it, for a while.
            call.response.header(HttpHeaders.CacheControl, "no-store")
            if (url == null) {
                call.respond(
                    HttpStatusCode.NotFound,
                    WebPresentationLinkResponse(error = "No presentation with the id $presentationId in this workspace.")
                )
            } else {
                call.respond(HttpStatusCode.OK, WebPresentationLinkResponse(url = url))
            }
        }
    }

    get("/${EndPoints.webPresentationContent()}") {
        val userId = call.requirePremiumUserId(writeopiaDb, debug) ?: return@get
        val workspaceId = call.pathParameters["workspaceId"].orEmpty()
        val presentationId = call.pathParameters["presentationId"].orEmpty()

        runIfMember(userId, workspaceId, writeopiaDb, debug) {
            when (val result = service.content(workspaceId, presentationId)) {
                is WebPresentationsService.Content.Found -> call.respond(
                    HttpStatusCode.OK,
                    WebPresentationContentResponse(editable = result.content != null, content = result.content)
                )

                else -> call.respond(
                    HttpStatusCode.NotFound,
                    WebPresentationContentResponse(error = "No presentation with the id $presentationId in this workspace.")
                )
            }
        }
    }

    put("/${EndPoints.webPresentationContent()}") {
        val userId = call.requirePremiumUserId(writeopiaDb, debug) ?: return@put
        val workspaceId = call.pathParameters["workspaceId"].orEmpty()
        val presentationId = call.pathParameters["presentationId"].orEmpty()

        runIfMember(userId, workspaceId, writeopiaDb, debug) {
            val request = try {
                call.receive<UpdateWebPresentationContentRequest>()
            } catch (e: Exception) {
                call.respond(HttpStatusCode.BadRequest, WebPresentationContentResponse(error = "Invalid request."))
                return@runIfMember
            }
            val result = try {
                service.updateContent(workspaceId, presentationId, userId, request.content)
            } catch (e: Exception) {
                logger.error("Updating the texts of presentation $presentationId failed", e)
                call.respond(
                    HttpStatusCode.InternalServerError,
                    WebPresentationContentResponse(error = "The presentation could not be updated. Please try again.")
                )
                return@runIfMember
            }
            when (result) {
                is WebPresentationsService.Content.Updated -> {
                    val favorite = presentationId in service.favorites(userId, workspaceId)
                    call.respond(
                        HttpStatusCode.OK,
                        WebPresentationContentResponse(
                            editable = true,
                            content = result.content,
                            presentation = result.presentation.toApi(favorite),
                        )
                    )
                }

                is WebPresentationsService.Content.Invalid ->
                    call.respond(HttpStatusCode.BadRequest, WebPresentationContentResponse(editable = true, error = result.message))

                else -> call.respond(
                    HttpStatusCode.NotFound,
                    WebPresentationContentResponse(error = "No presentation with the id $presentationId in this workspace.")
                )
            }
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
            val updated = try {
                val changed = service.update(workspaceId, presentationId, userId, request.folderId, request.favorite)
                val published = request.published
                if (changed == null || published == null) changed else service.setPublished(workspaceId, presentationId, published)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error("Changing the presentation $presentationId failed", e)
                call.respond(
                    HttpStatusCode.InternalServerError,
                    PublishWebPresentationResponse(error = "The presentation could not be changed. Please try again.")
                )
                return@runIfMember
            }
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
            if (service.delete(workspaceId, presentationId)) {
                call.respond(HttpStatusCode.OK)
            } else {
                call.respond(HttpStatusCode.NotFound, "Presentation not found")
            }
        }
    }
}

/**
 * Debug mode: the page comes from this origin, so the browser runs it in a sandbox of its own
 * origin, away from the cookies of this one.
 */
private suspend fun ApplicationCall.respondSandboxedPage(page: ByteArray) {
    response.header("Content-Security-Policy", SANDBOX)
    response.header(HttpHeaders.CacheControl, "no-store")
    respondBytes(page, ContentType.Text.Html.withParameter("charset", "utf-8"))
}

/** Scripts, links and forms work; the page gets an origin of its own (no cookies, no storage of ours). */
private const val SANDBOX =
    "sandbox allow-scripts allow-popups allow-popups-to-escape-sandbox allow-forms allow-modals allow-downloads"

private fun WebPresentationJob.toApi(presentation: WebPresentationApi?) = WebPresentationJobApi(
    id = id,
    documentId = documentId,
    status = status,
    presentation = presentation,
    error = error,
)

/** The longest title and brief the presentation assistant may send (its interview writes less). */
private const val MAX_BRIEF_TITLE_LENGTH = 80
private const val MAX_BRIEF_LENGTH = 4_000
