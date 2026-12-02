package io.writeopia.backend.models

/**
 * Where the presentations written as web pages are kept: one HTML page each, public, on an
 * origin of its own (never writeopia.io: the page runs the script of whoever wrote it, and must
 * not run it next to the sessions of the people who open it).
 */
interface WebPresentationStorage {
    /**
     * Writes the page of [presentationId] in [workspaceId], replacing the one there.
     * @return The public URL of the page.
     */
    suspend fun store(workspaceId: String, presentationId: String, html: ByteArray): String

    /** Removes the page of [presentationId]. Nothing happens when it is already gone. */
    suspend fun delete(workspaceId: String, presentationId: String)

    /** Removes every page of [workspaceId], for the deletion of the workspace. */
    suspend fun deleteWorkspace(workspaceId: String)

    /**
     * The page itself, for a storage that has no public place of its own (debug mode): the
     * backend then serves it. Null for a storage whose URL already serves the page.
     */
    suspend fun page(presentationId: String): ByteArray? = null

    /** The page as it is stored, to change its texts; null when it is gone. */
    suspend fun read(workspaceId: String, presentationId: String): ByteArray? = page(presentationId)
}
