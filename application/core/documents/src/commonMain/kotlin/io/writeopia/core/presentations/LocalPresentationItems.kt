package io.writeopia.core.presentations

import io.writeopia.common.utils.presentations.LocalPresentationStatus
import io.writeopia.common.utils.presentations.PresentationMenuItem
import io.writeopia.localpresentations.LocalPresentation
import io.writeopia.localpresentations.LocalPresentations
import io.writeopia.localpresentations.LocalPresentationsProvider
import io.writeopia.sdk.models.utils.ResultData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.time.Duration.Companion.minutes

/** The presentations made on this computer, as items of the documents menu. */
internal fun LocalPresentations.listenForMenuItems(workspaceId: String): Flow<List<PresentationMenuItem>> =
    combine(presentations, working) { presentations, working ->
        presentations.map { it.toMenuItem(workspaceId, isWorking = it.id in working) }
    }.distinctUntilChanged(::showTheSame)

internal fun LocalPresentation.toMenuItem(workspaceId: String, isWorking: Boolean) = PresentationMenuItem(
    id = id,
    title = title,
    createdAt = info.createdAt,
    lastUpdatedAt = info.updatedAt,
    workspaceId = workspaceId,
    favorite = info.favorite,
    parentId = info.folderId,
    url = "",
    documentId = "",
    localStatus = when {
        isWorking -> LocalPresentationStatus.WRITING
        isFinished -> LocalPresentationStatus.READY
        else -> LocalPresentationStatus.UNFINISHED
    },
)

/** Typing in a slide changes the time of its presentation: the menu isn't made again for each letter. */
private fun showTheSame(old: List<PresentationMenuItem>, new: List<PresentationMenuItem>): Boolean =
    old.size == new.size &&
        old.zip(new).all { (before, after) ->
            before.copy(lastUpdatedAt = after.lastUpdatedAt) == after && after.lastUpdatedAt - before.lastUpdatedAt < 1.minutes
        }

/** Where the browser opens a presentation of this computer, or why it can't yet. */
suspend fun localPresentationLink(workspaceId: String, id: String): ResultData<String> {
    val library = LocalPresentationsProvider.forWorkspace(workspaceId)
    return when {
        library?.get(id)?.deck == null ->
            ResultData.Error(Exception("It has no slides yet. The documents menu shows how it goes."))

        else -> library.url(id)?.let { ResultData.Complete(it) }
            ?: ResultData.Error(Exception("The presentation could not be shown on this computer."))
    }
}
