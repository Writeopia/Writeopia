package io.writeopia.claudecode

import io.writeopia.core.presentations.api.WebPresentation
import io.writeopia.core.presentations.api.WebPresentationsApi
import io.writeopia.sdk.models.utils.ResultData

/**
 * The presentations Claude Code writes as web pages and publishes: the page goes to the backend,
 * which keeps it in a public bucket and answers with its link. Online workspaces only.
 */
interface LivePresentations {
    /**
     * Publishes [html]; with [presentationId], replaces that presentation's page and keeps its
     * link. [folderId] is the folder whose documents menu shows it; null keeps the folder of a
     * presentation published before.
     */
    suspend fun publish(
        documentId: String,
        title: String,
        html: String,
        presentationId: String?,
        folderId: String?,
    ): Result<WebPresentation>

    /** The presentations of [documentId] published so far. */
    suspend fun list(documentId: String): Result<List<WebPresentation>>
}

/** The presentations of the online workspace open in the app, through the backend. */
class ApiLivePresentations(
    private val api: WebPresentationsApi,
    /** The id of the workspace open, or null when it is the offline one. */
    private val onlineWorkspaceId: suspend () -> String?,
) : LivePresentations {

    override suspend fun publish(
        documentId: String,
        title: String,
        html: String,
        presentationId: String?,
        folderId: String?,
    ): Result<WebPresentation> {
        val workspaceId = onlineWorkspaceId() ?: return Result.failure(Exception(OFFLINE))
        return api.publish(workspaceId, documentId, title, html, presentationId, folderId).toResult()
    }

    override suspend fun list(documentId: String): Result<List<WebPresentation>> {
        val workspaceId = onlineWorkspaceId() ?: return Result.failure(Exception(OFFLINE))
        return api.presentations(workspaceId, documentId).toResult()
    }

    private fun <T> ResultData<T>.toResult(): Result<T> =
        when (this) {
            is ResultData.Complete -> Result.success(data)
            is ResultData.Error -> Result.failure(Exception(exception?.message ?: "Writeopia could not reach its server."))
            else -> Result.failure(Exception("Writeopia could not reach its server."))
        }

    companion object {
        const val OFFLINE =
            "Presentations are published by the Writeopia cloud: the person must sign in to an online " +
                "workspace (premium) in the app. The offline workspace can't publish."
    }
}
