package io.writeopia.api.embeddings

/**
 * Deletes the embeddings of a workspace whether or not embeddings are made now. Before each
 * workspace delete it checks that the tables exist (`to_regclass`, which never fails on a missing
 * table, so a transaction around it isn't aborted): absent tables mean nothing to delete, and a
 * failed check throws, so the deletion fails and can be asked again instead of reporting success
 * with the rows left behind. The deletes don't read vectors, so the dimension doesn't matter.
 */
class EmbeddingCleanupStore(
    private val store: PgVectorEmbeddingStore,
) : EmbeddingStore by store {

    override fun deleteDocumentsByWorkspace(workspaceId: String) {
        if (store.hasTables()) store.deleteDocumentsByWorkspace(workspaceId)
    }

    override fun deleteFoldersByWorkspace(workspaceId: String) {
        if (store.hasTables()) store.deleteFoldersByWorkspace(workspaceId)
    }
}
