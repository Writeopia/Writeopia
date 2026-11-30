package io.writeopia.api.documents.webpresentation

import io.writeopia.app.endpoints.EndPoints
import io.writeopia.backend.models.WebPresentationStorage
import java.util.concurrent.ConcurrentHashMap

/**
 * The pages in memory, for debug mode, where there is no bucket: the backend serves them itself at
 * the public link of the presentation (sandboxed, see [webPresentationsRoute]).
 */
class DebugWebPresentationStorage(
    private val baseUrl: String = System.getenv("WRITEOPIA_DEBUG_BASE_URL") ?: "http://localhost:8080",
) : WebPresentationStorage {

    private val pages = ConcurrentHashMap<String, Pair<String, ByteArray>>()

    override suspend fun store(workspaceId: String, presentationId: String, html: ByteArray): String {
        pages[presentationId] = workspaceId to html
        return "${baseUrl.trimEnd('/')}/${EndPoints.publicWebPresentation(presentationId)}"
    }

    override suspend fun delete(workspaceId: String, presentationId: String) {
        pages.remove(presentationId)
    }

    override suspend fun deleteWorkspace(workspaceId: String) {
        pages.entries.removeIf { (_, page) -> page.first == workspaceId }
    }

    override suspend fun page(presentationId: String): ByteArray? = pages[presentationId]?.second
}
