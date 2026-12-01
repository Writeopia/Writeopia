package io.writeopia.core.presentations.api

import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.writeopia.sdk.serialization.request.UpdateWebPresentationRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.writeopia.app.endpoints.EndPoints
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.sdk.serialization.json.writeopiaJson
import io.writeopia.sdk.serialization.request.PublishWebPresentationRequest
import io.writeopia.sdk.serialization.request.GenerateWebPresentationRequest
import io.writeopia.sdk.serialization.response.PublishWebPresentationResponse
import io.writeopia.sdk.serialization.response.WebPresentationApi
import io.writeopia.sdk.serialization.response.WebPresentationsResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** A presentation published as a web page: [url] opens it, for anyone with the link. */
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
    companion object {
        const val ROOT_FOLDER = "root"
    }
}

open class WebPresentationException(message: String) : Exception(message)

/** The workspace has no such presentation (unpublished, maybe on another device). */
class WebPresentationNotFound(message: String) : WebPresentationException(message)

/**
 * The presentations written as web pages (by Claude Code, or by the cloud AI from the editor) of
 * an online workspace: the backend puts each page in a public bucket and answers with its link.
 */
class WebPresentationsApi(
    private val clientProvider: () -> HttpClient,
    private val baseUrl: String,
    private val json: Json = writeopiaJson,
) {
    constructor(client: HttpClient, baseUrl: String) : this({ client }, baseUrl)

    private val client: HttpClient get() = clientProvider()

    /**
     * Publishes [html]; with [presentationId], replaces that presentation's page and keeps its
     * link. [folderId] is the folder whose documents menu shows it (unchanged when null on a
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
        if (workspaceId == Workspace.disconnectedWorkspace().id) {
            throw WebPresentationException("The offline workspace can't publish presentations.")
        }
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
     * The cloud AI writes a presentation of the document as a web page and the backend publishes
     * it, in the folder of the document unless [folderId] says otherwise. The document must be on
     * the backend (synced).
     */
    suspend fun generate(
        workspaceId: String,
        documentId: String,
        folderId: String? = null,
    ): ResultData<WebPresentation> = request {
        if (workspaceId == Workspace.disconnectedWorkspace().id) {
            throw WebPresentationException("The offline workspace can't publish presentations.")
        }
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
            val message = when (response.status) {
                // The status says more than a body the gateway may have written.
                HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden -> errorMessage(response.status, text)
                HttpStatusCode.ServiceUnavailable -> body?.error ?: "The cloud AI is not available right now."
                HttpStatusCode.GatewayTimeout -> "The AI took too long to write the slides. Please try again."
                else -> body?.error ?: errorMessage(response.status, text)
            }
            throw WebPresentationException(message)
        }
    }

    suspend fun presentations(workspaceId: String, documentId: String): ResultData<List<WebPresentation>> = request {
        val response = client.get("$baseUrl/${EndPoints.documentWebPresentations(workspaceId, documentId)}")
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) throw WebPresentationException(errorMessage(response.status, text))
        json.decodeFromString<WebPresentationsResponse>(text).presentations.map { it.toModel() }
    }

    /** Moves the presentation to [folderId] and/or sets the person's [favorite], without its page. */
    suspend fun update(
        workspaceId: String,
        presentationId: String,
        folderId: String? = null,
        favorite: Boolean? = null,
    ): ResultData<WebPresentation> = request {
        val response = client.put("$baseUrl/${EndPoints.webPresentation(workspaceId, presentationId)}") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    UpdateWebPresentationRequest.serializer(),
                    UpdateWebPresentationRequest(folderId = folderId, favorite = favorite)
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

    /** Takes the page down: its link stops working. */
    suspend fun unpublish(workspaceId: String, presentationId: String): ResultData<Unit> = request {
        val response = client.delete("$baseUrl/${EndPoints.webPresentation(workspaceId, presentationId)}")
        // Already gone is as good as unpublished.
        if (!response.status.isSuccess() && response.status != HttpStatusCode.NotFound) {
            throw WebPresentationException(errorMessage(response.status, response.bodyAsText()))
        }
        changes.tryEmit(Unit)
    }

    companion object {
        /**
         * Says a presentation was published or unpublished from this app (by Claude Code or in a
         * menu), so the screens that show them read them again.
         */
        val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    }

    private fun errorMessage(status: HttpStatusCode, body: String): String =
        when (status) {
            HttpStatusCode.Unauthorized -> "The Writeopia session ended. Sign in again in the app."
            HttpStatusCode.Forbidden -> "Publishing presentations needs a premium account in an online workspace."
            HttpStatusCode.PayloadTooLarge -> "The page is too large to publish (at most 3 MB)."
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
