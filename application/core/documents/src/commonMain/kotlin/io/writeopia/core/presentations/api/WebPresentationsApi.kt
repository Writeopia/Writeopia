@file:OptIn(ExperimentalTime::class)

package io.writeopia.core.presentations.api

import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.writeopia.sdk.serialization.request.UpdateWebPresentationRequest
import io.writeopia.sdk.serialization.request.EditWebPresentationSlidesRequest
import io.writeopia.sdk.serialization.request.EditedSlideApi
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.writeopia.app.endpoints.EndPoints
import io.writeopia.commonui.sharing.ItemAccess
import io.writeopia.commonui.sharing.ItemSharing
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.sdk.serialization.json.writeopiaJson
import io.writeopia.sdk.serialization.request.PublishWebPresentationRequest
import io.writeopia.sdk.serialization.request.GenerateWebPresentationRequest
import io.writeopia.sdk.serialization.request.GenerateBriefWebPresentationRequest
import io.writeopia.sdk.serialization.request.ShareItemRequest
import io.writeopia.sdk.serialization.response.ItemAccessResponse
import io.writeopia.sdk.serialization.response.PublishWebPresentationResponse
import io.writeopia.sdk.serialization.response.WebPresentationApi
import io.writeopia.sdk.serialization.response.WebPresentationLinkResponse
import io.writeopia.sdk.serialization.response.WebPresentationsResponse
import io.writeopia.sdk.serialization.response.WebPresentationJobApi
import io.writeopia.sdk.serialization.data.WebPresentationContentApi
import io.writeopia.sdk.serialization.request.UpdateWebPresentationContentRequest
import io.writeopia.sdk.serialization.response.WebPresentationContentResponse
import io.writeopia.sdk.serialization.response.WebPresentationJobStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * A presentation written as a web page, private to its workspace unless published. [url] is its
 * public link, empty while it is private: [WebPresentationsApi.link] then says where to open it.
 */
data class WebPresentation(
    val id: String,
    val documentId: String,
    val title: String,
    val url: String,
    val updatedAt: Long,
    /** The folder whose documents menu shows it, [ROOT_FOLDER] for the top level. */
    val folderId: String = ROOT_FOLDER,
    /** Whether the person marked it as a favorite (favorites are per person). */
    val favorite: Boolean = false,
    val createdAt: Long = updatedAt,
) {
    val isPublished: Boolean get() = url.isNotBlank()

    companion object {
        const val ROOT_FOLDER = "root"
    }
}

open class WebPresentationException(message: String) : Exception(message)

/** The backend doesn't have the document (yet): a new document may still be on its way. */
class WebPresentationDocumentNotFound(message: String) : WebPresentationException(message)

/** The workspace has no such presentation (deleted, maybe on another device). */
class WebPresentationNotFound(message: String) : WebPresentationException(message)

/**
 * The presentations written as web pages (by Claude Code, or by the cloud AI from the editor) of
 * an online workspace: the backend keeps each page private, and public too while it is published.
 */
class WebPresentationsApi(
    private val clientProvider: () -> HttpClient,
    private val baseUrl: String,
    private val json: Json = writeopiaJson,
    private val pollIntervalMs: Long = 2_000,
    private val pollLimitMs: Long = 6 * 60 * 1000L,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    constructor(client: HttpClient, baseUrl: String) : this({ client }, baseUrl)

    private val client: HttpClient get() = clientProvider()

    /**
     * Saves [html] as a private presentation; with [presentationId], replaces that presentation's
     * page, which stays private or public at the same link. [folderId] is the folder whose documents menu shows it (unchanged when null on a
     * presentation published before, the top level on a new one).
     */
    suspend fun publish(
        workspaceId: String,
        documentId: String,
        title: String,
        html: String,
        presentationId: String? = null,
        folderId: String? = null,
    ): ResultData<WebPresentation> = request {
        requireOnline(workspaceId)
        val response = client.post("$baseUrl/${EndPoints.documentWebPresentations(workspaceId, documentId)}") {
            contentType(ContentType.Application.Json)
            // Encoded here, so the call doesn't depend on the plugins of the client.
            setBody(
                json.encodeToString(
                    PublishWebPresentationRequest.serializer(),
                    PublishWebPresentationRequest(
                        title = title,
                        html = html,
                        presentationId = presentationId,
                        folderId = folderId,
                    )
                )
            )
        }
        val text = response.bodyAsText()
        val body = try {
            json.decodeFromString<PublishWebPresentationResponse>(text)
        } catch (e: SerializationException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
        val presentation = body?.presentation
        if (response.status.isSuccess() && presentation != null) {
            presentation.toModel().also { changes.tryEmit(Unit) }
        } else {
            throw WebPresentationException(body?.error ?: errorMessage(response.status, text))
        }
    }

    /**
     * The cloud AI makes a presentation of the document as a web page and the backend publishes
     * it, in the folder of the document unless [folderId] says otherwise. The document must be on
     * the backend (synced). The making runs in the background on the backend: this starts it and
     * follows it, telling each stage to [onStage] (see [stageText]), until the page is published.
     */
    suspend fun generate(
        workspaceId: String,
        documentId: String,
        folderId: String? = null,
        onStage: (String) -> Unit = {},
    ): ResultData<WebPresentation> = startAndFollow(workspaceId, onStage) { startGeneration(workspaceId, documentId, folderId) }

    /**
     * Starts the making of [generate] and answers its job at once, for a follower that outlives the
     * screen ([io.writeopia.core.presentations.jobs.PresentationJobFollower]).
     */
    suspend fun startGeneration(
        workspaceId: String,
        documentId: String,
        folderId: String? = null,
    ): ResultData<WebPresentationJobApi> = request {
        requireOnline(workspaceId)
        val response = client.post("$baseUrl/${EndPoints.generateWebPresentation(workspaceId, documentId)}") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    GenerateWebPresentationRequest.serializer(),
                    GenerateWebPresentationRequest(folderId = folderId)
                )
            )
        }
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) {
            val body = decodeOrNull<PublishWebPresentationResponse>(text)
            val message = when (response.status) {
                // The status says more than a body the gateway may have written.
                HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden -> errorMessage(response.status, text)
                HttpStatusCode.ServiceUnavailable -> body?.error ?: "The cloud AI is not available right now."
                else -> body?.error ?: errorMessage(response.status, text)
            }
            if (response.status == HttpStatusCode.NotFound) throw WebPresentationDocumentNotFound(message)
            throw WebPresentationException(message)
        }
        decodeOrNull<WebPresentationJobApi>(text) ?: throw WebPresentationException("Something went wrong. Please try again.")
    }

    /**
     * The presentation assistant: the cloud AI makes a presentation from [brief] (what its
     * interview learned), with no document, and publishes it in [folderId] (the top level when
     * null). Followed like [generate], each stage told to [onStage].
     */
    suspend fun generateFromBrief(
        workspaceId: String,
        title: String,
        brief: String,
        folderId: String? = null,
        onStage: (String) -> Unit = {},
    ): ResultData<WebPresentation> =
        startAndFollow(workspaceId, onStage) { startFromBrief(workspaceId, title, brief, folderId) }

    /** Starts the making of [generateFromBrief] and answers its job at once, like [startGeneration]. */
    suspend fun startFromBrief(
        workspaceId: String,
        title: String,
        brief: String,
        folderId: String? = null,
    ): ResultData<WebPresentationJobApi> = request {
        requireOnline(workspaceId)
        val response = client.post("$baseUrl/${EndPoints.generateBriefWebPresentation(workspaceId)}") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    GenerateBriefWebPresentationRequest.serializer(),
                    GenerateBriefWebPresentationRequest(title = title, brief = brief, folderId = folderId)
                )
            )
        }
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) {
            val body = decodeOrNull<PublishWebPresentationResponse>(text)
            val message = when (response.status) {
                HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden -> errorMessage(response.status, text)
                HttpStatusCode.ServiceUnavailable -> body?.error ?: "The cloud AI is not available right now."
                else -> body?.error ?: errorMessage(response.status, text)
            }
            throw WebPresentationException(message)
        }
        decodeOrNull<WebPresentationJobApi>(text) ?: throw WebPresentationException("Something went wrong. Please try again.")
    }

    private suspend fun startAndFollow(
        workspaceId: String,
        onStage: (String) -> Unit,
        start: suspend () -> ResultData<WebPresentationJobApi>,
    ): ResultData<WebPresentation> =
        when (val started = start()) {
            is ResultData.Complete -> follow(workspaceId, started.data, onStage)
            is ResultData.Error -> ResultData.Error(started.exception)
            else -> ResultData.Error(WebPresentationException("Something went wrong. Please try again."))
        }

    /**
     * Follows a started job until its page is published, telling each stage to [onStage]: reads it
     * every [pollIntervalMs], for at most [pollLimitMs]. Says the presentations [changes] when done.
     */
    suspend fun follow(
        workspaceId: String,
        started: WebPresentationJobApi,
        onStage: (String) -> Unit = {},
    ): ResultData<WebPresentation> = request {
        followJob(workspaceId, started, onStage).also { changes.tryEmit(Unit) }
    }

    /**
     * Reads the job once. Null when it could not be read for now (offline, a 5xx): asking again
     * may work. Throws [WebPresentationException] when asking again won't help.
     */
    suspend fun readJob(workspaceId: String, jobId: String): WebPresentationJobApi? =
        try {
            val response = client.get("$baseUrl/${EndPoints.webPresentationJob(workspaceId, jobId)}")
            when {
                response.status == HttpStatusCode.NotFound ->
                    throw WebPresentationException("The presentation could not be found. Please try again.")

                response.status == HttpStatusCode.Unauthorized || response.status == HttpStatusCode.Forbidden ->
                    throw WebPresentationException(errorMessage(response.status, ""))

                response.status.isSuccess() -> decodeOrNull<WebPresentationJobApi>(response.bodyAsText())
                // Like the Mac app: a 4xx won't get better by asking again, a 5xx may.
                response.status.value in 400..499 ->
                    throw WebPresentationException(errorMessage(response.status, response.bodyAsText()))

                else -> null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: WebPresentationException) {
            throw e
        } catch (e: Exception) {
            // Offline for a moment.
            null
        }

    /**
     * Asks the backend to stop the job: it ends failed and publishes nothing, unless it was
     * publishing already (then its page stands, and shows in the menu). Answers the job as it is
     * after the request.
     */
    suspend fun cancelJob(workspaceId: String, jobId: String): ResultData<WebPresentationJobApi> = request {
        val response = client.post("$baseUrl/${EndPoints.cancelWebPresentationJob(workspaceId, jobId)}")
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) throw WebPresentationException(errorMessage(response.status, text))
        val job = decodeOrNull<WebPresentationJobApi>(text) ?: throw WebPresentationException("Something went wrong. Please try again.")
        if (job.status == WebPresentationJobStatus.DONE) changes.tryEmit(Unit)
        job
    }

    private suspend fun followJob(workspaceId: String, started: WebPresentationJobApi, onStage: (String) -> Unit): WebPresentation {
        var job = started
        var lastStage: String? = null
        var failures = 0
        val deadline = now() + pollLimitMs
        while (true) {
            if (job.status != lastStage) {
                lastStage = job.status
                onStage(job.status)
            }
            when (job.status) {
                WebPresentationJobStatus.DONE ->
                    return job.presentation?.toModel() ?: throw WebPresentationException("Something went wrong. Please try again.")

                WebPresentationJobStatus.FAILED ->
                    throw WebPresentationException(job.error ?: "The AI could not make the presentation. Please try again.")
            }
            if (now() >= deadline) {
                throw WebPresentationException(
                    "The presentation is taking too long. It will show in the documents menu if it finishes."
                )
            }
            sleep(pollIntervalMs)

            val read = readJob(workspaceId, job.id)

            if (read == null) {
                failures++
                if (failures >= MAX_POLL_FAILURES) throw WebPresentationException("The connection was lost. Please try again.")
            } else {
                failures = 0
                job = read
            }
        }
    }

    private inline fun <reified T> decodeOrNull(text: String): T? =
        try {
            json.decodeFromString<T>(text)
        } catch (e: SerializationException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }

    suspend fun presentations(workspaceId: String, documentId: String): ResultData<List<WebPresentation>> = request {
        val response = client.get("$baseUrl/${EndPoints.documentWebPresentations(workspaceId, documentId)}")
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) throw WebPresentationException(errorMessage(response.status, text))
        json.decodeFromString<WebPresentationsResponse>(text).presentations.map { it.toModel() }
    }

    /**
     * The texts of a presentation, slide by slide; null when its page has none to edit (made by
     * Claude Code, or before editing existed).
     */
    suspend fun content(workspaceId: String, presentationId: String): ResultData<WebPresentationContentApi?> = request {
        val response = client.get("$baseUrl/${EndPoints.webPresentationContent(workspaceId, presentationId)}")
        val text = response.bodyAsText()
        if (response.status ==
            HttpStatusCode.NotFound
        ) {
            throw WebPresentationNotFound("The presentation was not found. It may have been deleted.")
        }
        if (!response.status.isSuccess()) throw WebPresentationException(errorMessage(response.status, text))
        val body = decodeOrNull<WebPresentationContentResponse>(text)
            ?: throw WebPresentationException("Something went wrong. Please try again.")
        body.content?.takeIf { body.editable }
    }

    /**
     * Puts [content] (the texts read with [content], changed) in the page and republishes it at
     * the same link. Only the texts may differ: the backend refuses other changes.
     */
    suspend fun updateContent(
        workspaceId: String,
        presentationId: String,
        content: WebPresentationContentApi,
    ): ResultData<WebPresentation> = request {
        val response = client.put("$baseUrl/${EndPoints.webPresentationContent(workspaceId, presentationId)}") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    UpdateWebPresentationContentRequest.serializer(),
                    UpdateWebPresentationContentRequest(content)
                )
            )
        }
        val text = response.bodyAsText()
        val body = decodeOrNull<WebPresentationContentResponse>(text)
        val presentation = body?.presentation
        when {
            response.status.isSuccess() && presentation != null -> presentation.toModel().also { changes.tryEmit(Unit) }
            response.status == HttpStatusCode.NotFound ->
                throw WebPresentationNotFound("The presentation was not found. It may have been deleted.")
            response.status == HttpStatusCode.Unauthorized || response.status == HttpStatusCode.Forbidden ->
                throw WebPresentationException(errorMessage(response.status, text))
            else -> throw WebPresentationException(body?.error ?: "The presentation could not be updated. Please try again.")
        }
    }

    /**
     * Every change of the edit screen at once: [slides] is the presentation as it should end up
     * (kept slides with their texts, new ones with how they should look, removed ones left out).
     * The cloud AI changes the page and the backend republishes it at the same link once it
     * checked the page has exactly these slides. It runs in the background on the backend: this
     * starts it and follows it, telling each stage to [onStage]. The texts must be read again
     * afterwards ([content]).
     */
    suspend fun editSlides(
        workspaceId: String,
        presentationId: String,
        slides: List<EditedSlideApi>,
        onStage: (String) -> Unit = {},
    ): ResultData<WebPresentation> = request {
        val response = client.post("$baseUrl/${EndPoints.webPresentationSlides(workspaceId, presentationId)}") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(EditWebPresentationSlidesRequest.serializer(), EditWebPresentationSlidesRequest(slides)))
        }
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) {
            val body = decodeOrNull<PublishWebPresentationResponse>(text)
            when (response.status) {
                HttpStatusCode.NotFound ->
                    throw WebPresentationNotFound("The presentation was not found. It may have been deleted.")

                HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden ->
                    throw WebPresentationException(errorMessage(response.status, text))

                HttpStatusCode.ServiceUnavailable ->
                    throw WebPresentationException(body?.error ?: "The cloud AI is not available right now.")

                else -> throw WebPresentationException(body?.error ?: errorMessage(response.status, text))
            }
        }
        val started = decodeOrNull<WebPresentationJobApi>(text)
            ?: throw WebPresentationException("Something went wrong. Please try again.")

        followJob(workspaceId, started, onStage).also { changes.tryEmit(Unit) }
    }

    /**
     * Where to open the presentation: its public link, or while it is private a temporary one, for
     * this person only and not to be kept. Asks the backend even with a [publicUrl], which another
     * member may have unpublished; it is only used when the backend doesn't answer.
     */
    suspend fun link(workspaceId: String, presentationId: String, publicUrl: String = ""): ResultData<String> = request {
        requireOnline(workspaceId)
        try {
            memberLink(workspaceId, presentationId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: WebPresentationNotFound) {
            throw e
        } catch (e: Exception) {
            publicUrl.ifBlank { throw e }
        }
    }

    private suspend fun memberLink(workspaceId: String, presentationId: String): String {
        val response = client.get("$baseUrl/${EndPoints.webPresentationLink(workspaceId, presentationId)}")
        val text = response.bodyAsText()
        if (response.status == HttpStatusCode.NotFound) {
            throw WebPresentationNotFound("The presentation was not found. It may have been deleted.")
        }
        if (!response.status.isSuccess()) throw WebPresentationException(errorMessage(response.status, text))
        return decodeOrNull<WebPresentationLinkResponse>(text)?.url
            ?: throw WebPresentationException("Something went wrong. Please try again.")
    }

    /** Who may open the presentation, to read and change in the Share dialog. */
    fun sharing(presentationId: String, workspaceId: suspend () -> String): ItemSharing = object : ItemSharing {
        private suspend fun online(): String = workspaceId().also(::requireOnline)

        override suspend fun access(): ResultData<ItemAccess> = request {
            accessOf(client.get("$baseUrl/${EndPoints.webPresentationAccess(online(), presentationId)}"))
        }

        override suspend fun share(email: String): ResultData<ItemAccess> = request {
            accessOf(
                client.post("$baseUrl/${EndPoints.webPresentationAccess(online(), presentationId)}") {
                    contentType(ContentType.Application.Json)
                    setBody(json.encodeToString(ShareItemRequest.serializer(), ShareItemRequest(email)))
                }
            )
        }

        override suspend fun remove(personId: String): ResultData<ItemAccess> = request {
            accessOf(
                client.delete(
                    "$baseUrl/${EndPoints.webPresentationAccessPerson(online(), presentationId, personId)}"
                )
            )
        }

        override suspend fun setPublic(isPublic: Boolean): ResultData<ItemAccess> =
            when (val result = setPublished(workspaceId(), presentationId, isPublic)) {
                // The link changes with it.
                is ResultData.Complete -> access()
                is ResultData.Error -> ResultData.Error(result.exception)
                else -> ResultData.Error()
            }
    }

    private suspend fun accessOf(response: HttpResponse): ItemAccess {
        val text = response.bodyAsText()
        val body = decodeOrNull<ItemAccessResponse>(text)
        return when {
            response.status.isSuccess() && body != null -> ItemAccess(
                isPublic = body.visibility == ItemAccessResponse.VISIBILITY_PUBLIC,
                link = body.link,
                people = body.people.map { ItemAccess.Person(id = it.id, email = it.email) },
            )

            response.status == HttpStatusCode.NotFound ->
                throw WebPresentationNotFound("The presentation was not found. It may have been deleted.")

            response.status == HttpStatusCode.Unauthorized || response.status == HttpStatusCode.Forbidden ->
                throw WebPresentationException(errorMessage(response.status, text))

            else -> throw WebPresentationException(
                body?.error ?: "The presentation could not be shared. Please try again."
            )
        }
    }

    private fun requireOnline(workspaceId: String) {
        if (workspaceId == Workspace.disconnectedWorkspace().id) {
            throw WebPresentationException("The offline workspace can't have presentations.")
        }
    }

    /** Makes the presentation public at its link, or private again. */
    suspend fun setPublished(workspaceId: String, presentationId: String, published: Boolean): ResultData<WebPresentation> =
        update(workspaceId, presentationId, published = published).also { result ->
            if (result is ResultData.Complete) changes.tryEmit(Unit)
        }

    /**
     * Moves the presentation to [folderId], sets the person's [favorite] and/or makes it public or
     * private ([published]), without its page.
     */
    suspend fun update(
        workspaceId: String,
        presentationId: String,
        folderId: String? = null,
        favorite: Boolean? = null,
        published: Boolean? = null,
    ): ResultData<WebPresentation> = request {
        requireOnline(workspaceId)
        val response = client.put("$baseUrl/${EndPoints.webPresentation(workspaceId, presentationId)}") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    UpdateWebPresentationRequest.serializer(),
                    UpdateWebPresentationRequest(folderId = folderId, favorite = favorite, published = published)
                )
            )
        }
        val text = response.bodyAsText()
        if (response.status == HttpStatusCode.NotFound) throw WebPresentationNotFound("No presentation $presentationId.")
        val presentation = try {
            json.decodeFromString<PublishWebPresentationResponse>(text).presentation
        } catch (e: SerializationException) {
            null
        }
        if (!response.status.isSuccess() || presentation == null) {
            throw WebPresentationException(errorMessage(response.status, text))
        }
        presentation.toModel()
    }

    /** Every presentation of the workspace, for the documents menu. */
    suspend fun workspacePresentations(workspaceId: String): ResultData<List<WebPresentation>> = request {
        val response = client.get("$baseUrl/${EndPoints.workspaceWebPresentations(workspaceId)}")
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) throw WebPresentationException(errorMessage(response.status, text))
        json.decodeFromString<WebPresentationsResponse>(text).presentations.map { it.toModel() }
    }

    /** Deletes the presentation: a public link stops working. */
    suspend fun delete(workspaceId: String, presentationId: String): ResultData<Unit> = request {
        val response = client.delete("$baseUrl/${EndPoints.webPresentation(workspaceId, presentationId)}")
        // Already gone is as good as deleted.
        if (!response.status.isSuccess() && response.status != HttpStatusCode.NotFound) {
            throw WebPresentationException(errorMessage(response.status, response.bodyAsText()))
        }
        changes.tryEmit(Unit)
    }

    companion object {
        private const val MAX_POLL_FAILURES = 3

        /** What the dialog says while a job is at [status]; the same table as the Mac app. */
        fun stageText(status: String): String =
            when (status) {
                WebPresentationJobStatus.QUEUED -> "Starting…"
                WebPresentationJobStatus.PLANNING -> "Planning the presentation…"
                WebPresentationJobStatus.WRITING -> "Writing the page…"
                WebPresentationJobStatus.CHECKING -> "Checking how it looks…"
                WebPresentationJobStatus.FIXING -> "Fixing what didn't look right…"
                WebPresentationJobStatus.PUBLISHING -> "Saving…"
                else -> "Working…"
            }

        /**
         * Says a presentation was made, changed or deleted from this app (by Claude Code or in a
         * menu), so the screens that show them read them again.
         */
        val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

        /** The presentation a finished job published; null while it runs, or when it failed. */
        fun presentationOf(job: WebPresentationJobApi): WebPresentation? = job.presentation?.toModel()
    }

    private fun errorMessage(status: HttpStatusCode, body: String): String =
        when (status) {
            HttpStatusCode.Unauthorized -> "The Writeopia session ended. Sign in again in the app."
            HttpStatusCode.Forbidden -> "Presentations need a premium account in an online workspace."
            HttpStatusCode.PayloadTooLarge -> "The page is too large (at most 3 MB)."
            else -> body.take(200).ifBlank { "Request failed with status $status" }
        }

    private inline fun <T> request(block: () -> T): ResultData<T> =
        try {
            ResultData.Complete(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ResultData.Error(e)
        }
}

private fun WebPresentationApi.toModel() = WebPresentation(
    id = id,
    documentId = documentId,
    title = title,
    url = url,
    updatedAt = updatedAt,
    folderId = folderId,
    favorite = favorite,
    createdAt = createdAt,
)
