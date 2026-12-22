package io.writeopia.backend.models

/**
 * Where the presentations written as web pages are kept: one HTML page each, in a private place.
 * While a presentation is published, a copy of its page is also public, on an origin of its own
 * (never writeopia.io: the page runs the script of whoever wrote it, and must not run it next to
 * the sessions of the people who open it).
 */
interface WebPresentationStorage {
    /** Writes the private page of [presentationId] in [workspaceId], replacing the one there. */
    suspend fun store(workspaceId: String, presentationId: String, html: ByteArray)

    /** Writes the public copy of the page, replacing the one there: [publicUrl] then opens it. */
    suspend fun publish(workspaceId: String, presentationId: String, html: ByteArray)

    /** Removes the public copy only. Nothing happens when there is none. */
    suspend fun unpublish(workspaceId: String, presentationId: String)

    /** The public link of the presentation, always the same. It works only while published. */
    fun publicUrl(workspaceId: String, presentationId: String): String

    /** A link that opens the private page for a short while, for a member of the workspace. */
    suspend fun temporaryUrl(workspaceId: String, presentationId: String): String

    /** Removes the page of [presentationId], and its public copy. Nothing happens when they are gone. */
    suspend fun delete(workspaceId: String, presentationId: String)

    /** Removes every page of [workspaceId], for the deletion of the workspace. */
    suspend fun deleteWorkspace(workspaceId: String)

    /** The private page as it is stored; null when it is gone. */
    suspend fun read(workspaceId: String, presentationId: String): ByteArray?

    /**
     * The public copy, for a storage that has no public place of its own (debug mode): the
     * backend then serves it. Null for a storage whose URL already serves the page.
     */
    suspend fun publicPage(presentationId: String): ByteArray? = null

    /** Like [publicPage], the private page a [temporaryUrl] with [key] opens; null for a wrong key. */
    suspend fun temporaryPage(presentationId: String, key: String): ByteArray? = null
}
