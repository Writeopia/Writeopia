package io.writeopia.api.documents.webpresentation

import io.writeopia.backend.models.WebPresentationStorage
import io.writeopia.sql.WriteopiaDbBackend
import io.writeopia.api.documents.webpresentation.generation.PresentationContent
import io.writeopia.sdk.serialization.data.WebPresentationContentApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Presentations written as web pages (by Claude Code or the cloud AI): the page goes to the
 * [WebPresentationStorage], the row says whose it is. A new one is private to its workspace, until
 * a member publishes it ([setPublished]).
 */
class WebPresentationsService(
    private val writeopiaDb: WriteopiaDbBackend,
    private val storage: WebPresentationStorage,
    private val now: () -> Long = System::currentTimeMillis,
    /** Whether the workspace is being deleted (or gone): a page written then is taken down again. */
    private val isWorkspaceClosed: (workspaceId: String) -> Boolean = { id -> writeopiaDb.isWorkspaceClosed(id, debug = false) },
) {
    sealed interface Result {
        data class Published(val presentation: WebPresentationRow) : Result

        data class Invalid(val message: String) : Result

        data class TooLarge(val message: String) : Result

        data object NotFound : Result
    }

    /**
     * Saves [html] as a presentation of [documentId], shown in the documents menu of
     * [folderId]. With [presentationId], replaces the page of that presentation (of the same
     * workspace), which stays private or public at the same link, and keeps its folder unless
     * [folderId] is given.
     * [fromBrief]: made by the presentation assistant from no document, so [documentId] is empty.
     */
    suspend fun publish(
        workspaceId: String,
        documentId: String,
        userId: String,
        title: String,
        html: String,
        presentationId: String?,
        folderId: String? = null,
        fromBrief: Boolean = false,
    ): Result {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return Result.Invalid("The title is required.")
        if (cleanTitle.length > MAX_TITLE_LENGTH) return Result.Invalid("The title is longer than $MAX_TITLE_LENGTH characters.")
        if (documentId.isBlank() && !fromBrief) return Result.Invalid("The document is required.")
        if (html.isBlank()) return Result.Invalid("The page is empty.")

        val bytes = html.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_HTML_BYTES) {
            return Result.TooLarge("The page has ${bytes.size} bytes; at most $MAX_HTML_BYTES are accepted.")
        }

        val previous = presentationId?.takeIf { it.isNotBlank() }?.let { id ->
            writeopiaDb.webPresentation(id, workspaceId) ?: return Result.NotFound
        }
        if (previous != null && previous.documentId != documentId) {
            return Result.Invalid("The presentation ${previous.id} belongs to another document.")
        }

        val id = previous?.id ?: UUID.randomUUID().toString()
        storage.store(workspaceId, id, bytes)
        val time = now()
        val row = WebPresentationRow(
            id = id,
            documentId = documentId,
            workspaceId = workspaceId,
            folderId = folderId?.trim()?.takeIf { it.isNotEmpty() } ?: previous?.folderId ?: ROOT_FOLDER,
            userId = userId,
            title = cleanTitle,
            url = storage.publicUrl(workspaceId, id),
            sizeBytes = bytes.size.toLong(),
            createdAt = previous?.createdAt ?: time,
            updatedAt = time,
            published = previous?.published ?: false,
        )
        if (previous == null) {
            writeopiaDb.saveWebPresentation(row)
        } else if (!writeopiaDb.updateWebPresentationPage(row)) {
            // Deleted while this page was being written: the page goes too.
            storage.delete(workspaceId, id)
            return Result.NotFound
        }

        // The workspace deletion takes the pages down after it starts; a publish that got in
        // before it may write after that, so it checks once its row is saved and undoes itself.
        if (isWorkspaceClosed(workspaceId)) {
            storage.delete(workspaceId, id)
            writeopiaDb.deleteWebPresentation(id, workspaceId)
            return Result.Invalid(WORKSPACE_BEING_DELETED)
        }
        return Result.Published(row.copy(published = refreshPublicCopy(workspaceId, id, bytes)))
    }

    sealed interface Content {
        /** [content] is null when the page has no content block: it can't be edited in the app. */
        data class Found(val content: WebPresentationContentApi?) : Content

        data class Updated(val presentation: WebPresentationRow, val content: WebPresentationContentApi) : Content

        data class Invalid(val message: String) : Content

        data object NotFound : Content
    }

    /** The texts of a presentation (its content block). */
    suspend fun content(workspaceId: String, presentationId: String): Content {
        writeopiaDb.webPresentation(presentationId, workspaceId) ?: return Content.NotFound
        val page = storage.read(workspaceId, presentationId)?.decodeToString() ?: return Content.NotFound
        return Content.Found(PresentationContent.extract(page))
    }

    /**
     * Puts [edited] texts in the page of the presentation, public or private as it was.
     * Only texts may change: the slides and keys must be those of the page, in the same order,
     * and the rest of the page stays byte for byte, so its design can't break.
     */
    suspend fun updateContent(workspaceId: String, presentationId: String, userId: String, edited: WebPresentationContentApi): Content {
        val row = writeopiaDb.webPresentation(presentationId, workspaceId) ?: return Content.NotFound
        val page = storage.read(workspaceId, presentationId)?.decodeToString() ?: return Content.NotFound
        val original = PresentationContent.extract(page)
            ?: return Content.Invalid("This presentation can't be edited in the app.")
        if (!PresentationContent.sameStructure(original, edited)) {
            return Content.Invalid("The texts don't match the presentation: it may have changed. Open it again to edit.")
        }
        PresentationContent.problems(edited).firstOrNull()?.let { return Content.Invalid(it) }

        val bytes = PresentationContent.replace(page, edited).toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_HTML_BYTES) return Content.Invalid("The texts make the page larger than $MAX_HTML_BYTES bytes.")

        storage.store(workspaceId, presentationId, bytes)
        val updated = row.copy(userId = userId, sizeBytes = bytes.size.toLong(), updatedAt = now())
        if (!writeopiaDb.updateWebPresentationPage(updated)) {
            // Deleted while the texts were being written: the page goes too.
            storage.delete(workspaceId, presentationId)
            return Content.NotFound
        }
        // Like publish: a deletion of the workspace that swept the pages while this one was
        // being written would leave it up, so it takes itself down.
        if (isWorkspaceClosed(workspaceId)) {
            storage.delete(workspaceId, presentationId)
            writeopiaDb.deleteWebPresentation(presentationId, workspaceId)
            return Content.Invalid(WORKSPACE_BEING_DELETED)
        }
        return Content.Updated(updated.copy(published = refreshPublicCopy(workspaceId, presentationId, bytes)), edited)
    }

    /**
     * Replaces the page of the presentation with [html], but only while its stored page is
     * still [basedOn] (the page the change was made from): a page changed meanwhile (texts updated,
     * another change) is left alone and the answer is [Result.Invalid].
     */
    suspend fun replacePage(workspaceId: String, presentationId: String, userId: String, html: String, basedOn: String): Result {
        val row = writeopiaDb.webPresentation(presentationId, workspaceId) ?: return Result.NotFound
        val bytes = html.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_HTML_BYTES) {
            return Result.TooLarge("The page has ${bytes.size} bytes; at most $MAX_HTML_BYTES are accepted.")
        }
        val current = storage.read(workspaceId, presentationId)?.decodeToString() ?: return Result.NotFound
        if (current != basedOn) return Result.Invalid(CHANGED_MEANWHILE)

        storage.store(workspaceId, presentationId, bytes)
        val updated = row.copy(userId = userId, sizeBytes = bytes.size.toLong(), updatedAt = now())
        if (!writeopiaDb.updateWebPresentationPage(updated)) {
            storage.delete(workspaceId, presentationId)
            return Result.NotFound
        }
        // Like publish: see updateContent.
        if (isWorkspaceClosed(workspaceId)) {
            storage.delete(workspaceId, presentationId)
            writeopiaDb.deleteWebPresentation(presentationId, workspaceId)
            return Result.Invalid(WORKSPACE_BEING_DELETED)
        }
        return Result.Published(updated.copy(published = refreshPublicCopy(workspaceId, presentationId, bytes)))
    }

    fun list(workspaceId: String, documentId: String): List<WebPresentationRow> =
        writeopiaDb.webPresentationsOf(workspaceId, documentId)

    fun listWorkspace(workspaceId: String): List<WebPresentationRow> =
        writeopiaDb.webPresentationsOfWorkspace(workspaceId)

    /** The presentations [userId] marked as favorites in [workspaceId]. */
    fun favorites(userId: String, workspaceId: String): Set<String> =
        writeopiaDb.favoritePresentationIds(userId, workspaceId)

    /**
     * Moves the presentation to [folderId] and/or sets the favorite of [userId], without its page.
     * Null when the workspace has no such presentation.
     */
    fun update(workspaceId: String, presentationId: String, userId: String, folderId: String?, favorite: Boolean?): WebPresentationRow? {
        val presentation = writeopiaDb.webPresentation(presentationId, workspaceId) ?: return null
        val folder = folderId?.trim()?.takeIf { it.isNotEmpty() }
        if (folder != null && folder != presentation.folderId) {
            writeopiaDb.moveWebPresentation(presentationId, workspaceId, folder)
        }
        if (favorite != null) {
            writeopiaDb.setPresentationFavorite(userId, presentationId, workspaceId, favorite, now())
        }
        return presentation.copy(folderId = folder ?: presentation.folderId)
    }

    /**
     * Makes the presentation public at its link, or private again. Null when the workspace has no
     * such presentation.
     */
    suspend fun setPublished(workspaceId: String, presentationId: String, published: Boolean): WebPresentationRow? {
        writeopiaDb.webPresentation(presentationId, workspaceId) ?: return null
        if (!published) {
            takePublicCopyDown(workspaceId, presentationId)
            return writeopiaDb.webPresentation(presentationId, workspaceId)
        }
        if (!writeopiaDb.setWebPresentationPublished(presentationId, workspaceId, true)) return null

        try {
            // The row first here too, so a page being written from now on goes to the public copy.
            val page = storage.read(workspaceId, presentationId)
                ?: error("The presentation $presentationId has no page.")
            refreshPublicCopy(workspaceId, presentationId, page)
        } catch (e: Exception) {
            withContext(NonCancellable) { takePublicCopyDown(workspaceId, presentationId) }
            throw e
        }
        return writeopiaDb.webPresentation(presentationId, workspaceId)
    }

    /**
     * Makes the presentation private. The copy goes before the row, so a failure leaves the row
     * saying it is public, to unpublish it again; and once more after it, for a page written in
     * between (a later one sees the row and takes its own copy down: [refreshPublicCopy]).
     */
    private suspend fun takePublicCopyDown(workspaceId: String, presentationId: String) {
        storage.unpublish(workspaceId, presentationId)
        writeopiaDb.setWebPresentationPublished(presentationId, workspaceId, false)
        storage.unpublish(workspaceId, presentationId)
    }

    /**
     * Where a member opens the presentation: its public link, or a temporary one while it is
     * private. Null when the workspace has no such presentation.
     */
    suspend fun link(workspaceId: String, presentationId: String): String? {
        val presentation = writeopiaDb.webPresentation(presentationId, workspaceId) ?: return null
        return if (presentation.published) presentation.url else storage.temporaryUrl(workspaceId, presentationId)
    }

    /**
     * Puts [page], just stored, in the public copy of a published presentation. The row is read
     * before and after: unpublished or deleted meanwhile, the copy goes. Answers whether the
     * presentation is published.
     */
    private suspend fun refreshPublicCopy(workspaceId: String, presentationId: String, page: ByteArray): Boolean {
        if (!isPublished(workspaceId, presentationId)) return false
        storage.publish(workspaceId, presentationId, page)
        if (isPublished(workspaceId, presentationId)) return true
        storage.unpublish(workspaceId, presentationId)
        return false
    }

    private fun isPublished(workspaceId: String, presentationId: String): Boolean =
        writeopiaDb.webPresentation(presentationId, workspaceId)?.published == true && !isWorkspaceClosed(workspaceId)

    /** Deletes the presentation, public or private; false when the workspace has no such one. */
    suspend fun delete(workspaceId: String, presentationId: String): Boolean {
        writeopiaDb.webPresentation(presentationId, workspaceId) ?: return false
        // The page goes before the row, so a failure leaves the row to try again; and once more
        // after it, for a republish that wrote the page in between (it finds no row and stops).
        storage.delete(workspaceId, presentationId)
        writeopiaDb.deleteWebPresentation(presentationId, workspaceId)
        storage.delete(workspaceId, presentationId)
        return true
    }

    companion object {
        /** A page with its pictures inside it stays well below; the local MCP server takes 4 MB. */
        const val MAX_HTML_BYTES = 3 * 1024 * 1024

        const val MAX_TITLE_LENGTH = 200

        const val ROOT_FOLDER = "root"

        const val WORKSPACE_BEING_DELETED = "The workspace is being deleted."

        const val CHANGED_MEANWHILE = "The presentation changed while the AI worked on it. Open it again and try once more."
    }
}
