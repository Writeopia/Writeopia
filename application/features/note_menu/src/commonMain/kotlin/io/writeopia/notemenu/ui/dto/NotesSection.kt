package io.writeopia.notemenu.ui.dto

import io.writeopia.commonui.dtos.MenuItemUi

/** The sections of the list arrangement, in the order they are shown, like the native apps. */
enum class NotesSectionType { FOLDERS, DOCUMENTS, PRESENTATIONS }

data class NotesSection(
    val type: NotesSectionType,
    /** Position of the first item of the section, counting the items of the sections above it. */
    val startPosition: Int,
    val items: List<MenuItemUi>
)

/** The items split by kind, each section keeping their order. Empty sections are left out. */
fun List<MenuItemUi>.toSections(): List<NotesSection> {
    val itemsByType = groupBy { item ->
        when (item) {
            is MenuItemUi.FolderUi -> NotesSectionType.FOLDERS
            is MenuItemUi.DocumentUi -> NotesSectionType.DOCUMENTS
            is MenuItemUi.PresentationUi -> NotesSectionType.PRESENTATIONS
        }
    }

    var position = 0

    return NotesSectionType.entries.mapNotNull { type ->
        itemsByType[type]?.let { items ->
            NotesSection(type, position, items).also { position += items.size }
        }
    }
}
