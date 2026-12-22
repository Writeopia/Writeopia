package io.writeopia.claudecode

import io.writeopia.core.presentations.api.WebPresentation
import io.writeopia.core.presentations.api.WebPresentationsApi
import io.writeopia.sdk.models.utils.ResultData

/**
 * The presentations Claude Code writes as web pages: the page goes to the backend, which keeps it
 * private to the workspace unless it is published. Online workspaces only.
 */
interface LivePresentations {
    /**
     * Saves [html]; with [presentationId], replaces that presentation's page. With [makePublic], it
     * is published too; else a new one is private and one made before stays as it was. [folderId] is the folder whose documents menu shows it; null keeps the folder of a
     * presentation made before.
     */
    suspend fun publish(
        documentId: String,
        title: String,
        html: String,
        presentationId: String?,
        folderId: String?,
        makePublic: Boolean,
    ): Result<WebPresentation>

    /** The presentations of [documentId], public or private. */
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
        makePublic: Boolean,
    ): Result<WebPresentation> {
        val workspaceId = onlineWorkspaceId() ?: return Result.failure(Exception(OFFLINE))
        val saved = api.publish(workspaceId, documentId, title, html, presentationId, folderId).toResult()
        val presentation = saved.getOrNull()
        if (!makePublic || presentation == null || presentation.isPublished) return saved

        return api.setPublished(workspaceId, presentation.id, published = true).toResult().recoverCatching { error ->
            throw Exception(
                "The page was saved (presentation_id: ${presentation.id}) but making it public failed, so it may still be private: " +
                    error.message
            )
        }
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
            "Presentations are kept by the Writeopia cloud: the person must sign in to an online " +
                "workspace (premium) in the app. The offline workspace can't have presentations."
    }
}
