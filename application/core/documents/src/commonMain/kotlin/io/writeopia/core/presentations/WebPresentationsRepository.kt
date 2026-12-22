@file:OptIn(ExperimentalTime::class)

package io.writeopia.core.presentations

import io.writeopia.common.utils.persistence.daos.LocalWebPresentation
import io.writeopia.common.utils.persistence.daos.WebPresentationCommonDao
import io.writeopia.common.utils.presentations.PresentationMenuItem
import io.writeopia.core.presentations.api.WebPresentation
import io.writeopia.core.presentations.api.WebPresentationNotFound
import io.writeopia.core.presentations.api.WebPresentationsApi
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.workspace.Workspace
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * The presentations Claude Code published, as the documents menu shows them: a local copy of each
 * card (title, link, folder, favorite; never the page), so they show offline. Moves and favorites
 * are kept here first and sent to the backend by [sync], like the pending favorites of the
 * documents; publishing and deleting need the backend.
 */
class WebPresentationsRepository(
    private val dao: WebPresentationCommonDao,
    private val api: WebPresentationsApi?,
) {
    private val state = MutableStateFlow<Map<String, List<LocalWebPresentation>>>(emptyMap())

    /** One sync or deletion at a time: a deletion can't be undone by a sync's older list. */
    private val syncLock = Mutex()

    /** Every read-modify-write of the local copy, so an edit is never written over by a sync. */
    private val localLock = Mutex()

    /** The presentations of [workspaceId], as menu items. */
    fun listen(workspaceId: String): Flow<List<PresentationMenuItem>> =
        state
            .onStart { if (workspaceId !in state.value) reload(workspaceId) }
            .map { all -> all[workspaceId].orEmpty().map { it.toMenuItem() } }
            .distinctUntilChanged()

    suspend fun byIds(ids: Iterable<String>, workspaceId: String): List<PresentationMenuItem> {
        val wanted = ids.toSet()
        return dao.byWorkspace(workspaceId).filter { it.id in wanted }.map { it.toMenuItem() }
    }

    /**
     * Sends what changed here, then reads the backend's list and keeps it, the changes the
     * backend didn't take yet aside. False when the backend couldn't be reached (the local copy
     * stays as it is). Only for an online workspace.
     */
    suspend fun sync(workspaceId: String): Boolean = syncLock.withLock {
        val api = api ?: return false
        for (presentation in dao.byWorkspace(workspaceId).filter { it.pendingFolder || it.pendingFavorite }) {
            val sent = api.update(
                workspaceId = workspaceId,
                presentationId = presentation.id,
                folderId = presentation.folderId.takeIf { presentation.pendingFolder },
                favorite = presentation.favorite.takeIf { presentation.pendingFavorite },
            )
            when {
                sent is ResultData.Complete -> localLock.withLock {
                    // Only what was sent is acknowledged: a change made meanwhile stays pending.
                    val now = dao.byWorkspace(workspaceId).firstOrNull { it.id == presentation.id } ?: return@withLock
                    val acknowledged = now.copy(
                        pendingFolder = now.pendingFolder && !(presentation.pendingFolder && now.folderId == presentation.folderId),
                        pendingFavorite = now.pendingFavorite &&
                            !(presentation.pendingFavorite && now.favorite == presentation.favorite),
                    )
                    if (acknowledged != now) dao.upsert(listOf(acknowledged))
                }

                (sent as? ResultData.Error)?.exception is WebPresentationNotFound ->
                    localLock.withLock { dao.delete(listOf(presentation.id)) }
            }
        }

        val remote = (api.workspacePresentations(workspaceId) as? ResultData.Complete)?.data
        if (remote == null) {
            reload(workspaceId)
            return false
        }
        localLock.withLock {
            val local = dao.byWorkspace(workspaceId).associateBy { it.id }
            val kept = remote.map { presentation ->
                val mine = local[presentation.id]
                presentation.toLocal(workspaceId).copy(
                    folderId = if (mine?.pendingFolder == true) mine.folderId else presentation.folderId,
                    favorite = if (mine?.pendingFavorite == true) mine.favorite else presentation.favorite,
                    pendingFolder = mine?.pendingFolder == true,
                    pendingFavorite = mine?.pendingFavorite == true,
                )
            }
            // Gone from the backend: deleted, here or on another device.
            dao.delete(local.keys - kept.map { it.id }.toSet())
            dao.upsert(kept)
        }
        reload(workspaceId)
        true
    }

    /**
     * Keeps a presentation just published (a job of the cloud AI that ended), so its card shows
     * on this device right away, without waiting for a [sync]. A move or favorite made here and
     * not sent yet stays. Waits for a sync under way, whose older list would delete the card.
     */
    suspend fun keep(presentation: WebPresentation, workspaceId: String) = syncLock.withLock {
        localLock.withLock {
            val mine = dao.byWorkspace(workspaceId).firstOrNull { it.id == presentation.id }
            dao.upsert(
                listOf(
                    presentation.toLocal(workspaceId).copy(
                        folderId = if (mine?.pendingFolder == true) mine.folderId else presentation.folderId,
                        favorite = if (mine?.pendingFavorite == true) mine.favorite else presentation.favorite,
                        pendingFolder = mine?.pendingFolder == true,
                        pendingFavorite = mine?.pendingFavorite == true,
                    )
                )
            )
        }
        reload(workspaceId)
    }

    /** Moves the presentations to [folderId] here, to send with the next [sync]. */
    suspend fun move(ids: Collection<String>, folderId: String, workspaceId: String) {
        change(ids, workspaceId) { it.copy(folderId = folderId, pendingFolder = true) }
    }

    /** Marks the presentations as favorites (or not) here, to send with the next [sync]. */
    suspend fun setFavorite(ids: Collection<String>, favorite: Boolean, workspaceId: String) {
        change(ids, workspaceId) { it.copy(favorite = favorite, pendingFavorite = true) }
    }

    /** Makes the presentation public at its link, or private again. Needs the network. */
    suspend fun setPublished(id: String, published: Boolean, workspaceId: String): Result<Unit> {
        val api = api ?: return Result.failure(Exception("This app can't publish presentations."))
        return when (val result = api.setPublished(workspaceId, id, published)) {
            is ResultData.Complete -> {
                keep(result.data, workspaceId)
                Result.success(Unit)
            }

            is ResultData.Error ->
                Result.failure(Exception(result.exception?.message ?: "Writeopia could not reach its server."))

            else -> Result.failure(Exception("Writeopia could not reach its server."))
        }
    }

    /**
     * Deletes the presentations on the backend and their cards here. Needs the network: the ones
     * that could not be deleted stay, and the reason is returned.
     */
    suspend fun delete(ids: Collection<String>, workspaceId: String): Result<Unit> = syncLock.withLock {
        val api = api ?: return Result.failure(Exception("This app can't delete presentations."))
        // The offline workspace has no backend: its cards (there should be none) stay.
        if (workspaceId == Workspace.disconnectedWorkspace().id) {
            return Result.failure(Exception("The offline workspace can't delete presentations."))
        }
        var failure: Throwable? = null
        val removed = ids.filter { id ->
            when (val result = api.delete(workspaceId, id)) {
                is ResultData.Complete -> true
                is ResultData.Error -> {
                    failure = result.exception ?: Exception("The presentation could not be deleted.")
                    false
                }
                else -> false
            }
        }
        localLock.withLock { dao.delete(removed) }
        reload(workspaceId)
        failure?.let { Result.failure(Exception(it.message ?: "Writeopia could not reach its server.")) }
            ?: Result.success(Unit)
    }

    private suspend fun change(
        ids: Collection<String>,
        workspaceId: String,
        transform: (LocalWebPresentation) -> LocalWebPresentation,
    ) {
        val wanted = ids.toSet()
        val changed = localLock.withLock {
            dao.byWorkspace(workspaceId).filter { it.id in wanted }.map(transform).also { changed ->
                if (changed.isNotEmpty()) dao.upsert(changed)
            }
        }
        if (changed.isEmpty()) return
        reload(workspaceId)
    }

    private suspend fun reload(workspaceId: String) {
        val presentations = dao.byWorkspace(workspaceId)
        state.update { all -> all + (workspaceId to presentations) }
    }
}

private fun WebPresentation.toLocal(workspaceId: String) = LocalWebPresentation(
    id = id,
    workspaceId = workspaceId,
    documentId = documentId,
    folderId = folderId,
    title = title,
    url = url,
    favorite = favorite,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

private fun LocalWebPresentation.toMenuItem() = PresentationMenuItem(
    id = id,
    title = title,
    createdAt = Instant.fromEpochMilliseconds(createdAt),
    lastUpdatedAt = Instant.fromEpochMilliseconds(updatedAt),
    workspaceId = workspaceId,
    favorite = favorite,
    parentId = folderId,
    url = url,
    documentId = documentId,
)
