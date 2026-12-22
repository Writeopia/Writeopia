package io.writeopia.api.documents.webpresentation

import io.writeopia.app.endpoints.EndPoints
import io.writeopia.backend.models.WebPresentationStorage
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * The pages in memory, for debug mode, where there is no bucket: the backend serves them itself at
 * the public link of the presentation (sandboxed, see [webPresentationsRoute]). A private one
 * opens there with a random key.
 */
class DebugWebPresentationStorage(
    private val baseUrl: String = System.getenv("WRITEOPIA_DEBUG_BASE_URL") ?: "http://localhost:8080",
) : WebPresentationStorage {

    private class Page(val workspaceId: String, val html: ByteArray)

    private val pages = ConcurrentHashMap<String, Page>()
    private val publicPages = ConcurrentHashMap<String, Page>()

    /** The presentation each key opens. */
    private val keys = ConcurrentHashMap<String, String>()

    override suspend fun store(workspaceId: String, presentationId: String, html: ByteArray) {
        pages[presentationId] = Page(workspaceId, html)
    }

    override suspend fun publish(workspaceId: String, presentationId: String, html: ByteArray) {
        publicPages[presentationId] = Page(workspaceId, html)
    }

    override suspend fun unpublish(workspaceId: String, presentationId: String) {
        publicPages.remove(presentationId)
    }

    override fun publicUrl(workspaceId: String, presentationId: String): String =
        "${baseUrl.trimEnd('/')}/${EndPoints.publicWebPresentation(presentationId)}"

    override suspend fun temporaryUrl(workspaceId: String, presentationId: String): String {
        val key = UUID.randomUUID().toString()
        keys[key] = presentationId
        return "${publicUrl(workspaceId, presentationId)}?key=$key"
    }

    override suspend fun delete(workspaceId: String, presentationId: String) {
        pages.remove(presentationId)
        publicPages.remove(presentationId)
    }

    override suspend fun deleteWorkspace(workspaceId: String) {
        pages.values.removeIf { it.workspaceId == workspaceId }
        publicPages.values.removeIf { it.workspaceId == workspaceId }
    }

    override suspend fun read(workspaceId: String, presentationId: String): ByteArray? =
        pages[presentationId]?.takeIf { it.workspaceId == workspaceId }?.html

    override suspend fun publicPage(presentationId: String): ByteArray? = publicPages[presentationId]?.html

    override suspend fun temporaryPage(presentationId: String, key: String): ByteArray? =
        if (keys[key] == presentationId) pages[presentationId]?.html else null
}
