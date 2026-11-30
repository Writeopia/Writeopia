package io.writeopia.core.presentations.api

import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.writeopia.app.endpoints.EndPoints
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.serialization.json.writeopiaJson
import io.writeopia.sdk.serialization.request.PublishWebPresentationRequest
import io.writeopia.sdk.serialization.response.PublishWebPresentationResponse
import io.writeopia.sdk.serialization.response.WebPresentationApi
import io.writeopia.sdk.serialization.response.WebPresentationsResponse
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** A presentation published as a web page: [url] opens it, for anyone with the link. */
data class WebPresentation(
    val id: String,
    val documentId: String,
    val title: String,
    val url: String,
    val updatedAt: Long,
)

class WebPresentationException(message: String) : Exception(message)

/**
 * The presentations written as web pages (by Claude Code) of an online workspace: the backend
 * puts each page in a public bucket and answers with its link.
 */
class WebPresentationsApi(
    private val clientProvider: () -> HttpClient,
    private val baseUrl: String,
    private val json: Json = writeopiaJson,
) {
    constructor(client: HttpClient, baseUrl: String) : this({ client }, baseUrl)

    private val client: HttpClient get() = clientProvider()

    /** Publishes [html]; with [presentationId], replaces that presentation's page and keeps its link. */
    suspend fun publish(
        workspaceId: String,
        documentId: String,
        title: String,
        html: String,
        presentationId: String? = null,
    ): ResultData<WebPresentation> = request {
        val response = client.post("$baseUrl/${EndPoints.documentWebPresentations(workspaceId, documentId)}") {
            contentType(ContentType.Application.Json)
            // Encoded here, so the call doesn't depend on the plugins of the client.
            setBody(
                json.encodeToString(
                    PublishWebPresentationRequest.serializer(),
                    PublishWebPresentationRequest(title = title, html = html, presentationId = presentationId)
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
            presentation.toModel()
        } else {
            throw WebPresentationException(body?.error ?: errorMessage(response.status, text))
        }
    }

    suspend fun presentations(workspaceId: String, documentId: String): ResultData<List<WebPresentation>> = request {
        val response = client.get("$baseUrl/${EndPoints.documentWebPresentations(workspaceId, documentId)}")
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) throw WebPresentationException(errorMessage(response.status, text))
        json.decodeFromString<WebPresentationsResponse>(text).presentations.map { it.toModel() }
    }

    /** Takes the page down: its link stops working. */
    suspend fun unpublish(workspaceId: String, presentationId: String): ResultData<Unit> = request {
        val response = client.delete("$baseUrl/${EndPoints.webPresentation(workspaceId, presentationId)}")
        if (!response.status.isSuccess()) throw WebPresentationException(errorMessage(response.status, response.bodyAsText()))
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
)
