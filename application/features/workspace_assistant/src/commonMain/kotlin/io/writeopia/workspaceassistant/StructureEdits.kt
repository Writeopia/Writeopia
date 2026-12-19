package io.writeopia.workspaceassistant

import io.writeopia.app.dto.ai.FolderTemplate
import io.writeopia.app.dto.ai.WorkspaceStructure

/**
 * The structure without the folder at [path] (its index among the top-level folders, then among
 * the folders of each parent), its subfolders and documents with it. A path that leads nowhere
 * leaves the structure as it is.
 */
fun WorkspaceStructure.withoutFolder(path: List<Int>): WorkspaceStructure =
    if (path.isEmpty()) this else copy(folders = folders.without(path))

private fun List<FolderTemplate>.without(path: List<Int>): List<FolderTemplate> {
    val index = path.first()
    if (index !in indices) return this
    if (path.size == 1) return filterIndexed { i, _ -> i != index }

    return mapIndexed { i, folder ->
        if (i == index) folder.copy(folders = folder.folders.without(path.drop(1))) else folder
    }
}
