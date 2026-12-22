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

/**
 * The structure without the document at [index] in the folder at [folderPath] (empty: the
 * documents outside any folder). A place that leads nowhere leaves the structure as it is.
 */
fun WorkspaceStructure.withoutDocument(folderPath: List<Int>, index: Int): WorkspaceStructure =
    if (folderPath.isEmpty()) {
        if (index in documents.indices) copy(documents = documents.filterIndexed { i, _ -> i != index }) else this
    } else {
        copy(folders = folders.withoutDocument(folderPath, index))
    }

private fun List<FolderTemplate>.withoutDocument(path: List<Int>, index: Int): List<FolderTemplate> {
    val at = path.first()
    if (at !in indices) return this

    return mapIndexed { i, folder ->
        when {
            i != at -> folder
            path.size > 1 -> folder.copy(folders = folder.folders.withoutDocument(path.drop(1), index))
            index in folder.documents.indices -> folder.copy(documents = folder.documents.filterIndexed { j, _ -> j != index })
            else -> folder
        }
    }
}

private fun List<FolderTemplate>.without(path: List<Int>): List<FolderTemplate> {
    val index = path.first()
    if (index !in indices) return this
    if (path.size == 1) return filterIndexed { i, _ -> i != index }

    return mapIndexed { i, folder ->
        if (i == index) folder.copy(folders = folder.folders.without(path.drop(1))) else folder
    }
}
