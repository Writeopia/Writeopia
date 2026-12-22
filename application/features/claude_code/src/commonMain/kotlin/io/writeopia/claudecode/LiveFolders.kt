package io.writeopia.claudecode

import io.writeopia.claudecode.mcp.LiveDocument
import io.writeopia.claudecode.mcp.LiveFolder
import io.writeopia.core.folders.repository.folder.FolderRepository
import io.writeopia.sdk.models.document.Folder
import io.writeopia.sdk.repository.DocumentRepository

/** The folders Claude Code can put documents in, and make. */
interface LiveFolders {
    /** The folder the person has open: new folders and documents go there unless told otherwise. */
    fun currentFolderId(): String

    suspend fun exists(folderId: String): Boolean

    /** Makes a folder named [name] inside [parentId] and returns its id. */
    suspend fun create(name: String, parentId: String): String

    /** Every folder of the workspace, deleted ones left out. */
    suspend fun list(): List<LiveFolder>

    /** The documents right inside [folderId] (not in its subfolders), deleted ones left out. */
    suspend fun documents(folderId: String): List<LiveDocument>

    /** The folder holding [documentId], or null when the app doesn't know the document. */
    suspend fun folderOf(documentId: String): String? = null
}

/**
 * The folders of the app's database, like the folders made from the side menu: the workspace
 * sync sends them to the backend.
 */
class RepositoryLiveFolders(
    private val folderRepository: FolderRepository,
    private val documentRepository: DocumentRepository,
    private val workspaceId: suspend () -> String,
    private val currentFolder: () -> String,
) : LiveFolders {

    override fun currentFolderId(): String = currentFolder()

    override suspend fun exists(folderId: String): Boolean {
        if (folderId == Folder.ROOT_PATH) return true
        val folder = folderRepository.getFolderById(folderId) ?: return false
        return !folder.deleted && folder.workspaceId == workspaceId()
    }

    override suspend fun create(name: String, parentId: String): String {
        val workspaceId = workspaceId()
        if (parentId != Folder.ROOT_PATH) {
            val parent = folderRepository.getFolderById(parentId)
            check(parent != null && !parent.deleted && parent.workspaceId == workspaceId) {
                "Writeopia has no folder with the id $parentId in this workspace."
            }
        }
        val folder = Folder.fromName(name, workspaceId).copy(parentId = parentId)
        folderRepository.createFolder(folder)
        folderRepository.refreshFolders()
        return folder.id
    }

    override suspend fun list(): List<LiveFolder> =
        folderRepository.getFoldersForWorkspace(workspaceId())
            .filter { folder -> !folder.deleted }
            .map { folder -> LiveFolder(folder.id, folder.title, folder.parentId) }

    override suspend fun folderOf(documentId: String): String? =
        documentRepository.loadDocumentById(documentId, workspaceId())
            ?.takeIf { document -> !document.deleted }
            ?.parentId

    override suspend fun documents(folderId: String): List<LiveDocument> =
        documentRepository.loadDocumentsForFolder(folderId, workspaceId())
            .filter { document -> !document.deleted }
            .map { document -> LiveDocument(document.id, document.title) }
}
