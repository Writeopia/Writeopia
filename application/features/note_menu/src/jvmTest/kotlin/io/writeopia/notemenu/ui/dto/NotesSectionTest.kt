package io.writeopia.notemenu.ui.dto

import io.writeopia.commonui.dtos.MenuItemUi
import kotlin.test.Test
import kotlin.test.assertEquals

class NotesSectionTest {

    @Test
    fun `items are split by kind and keep their order`() {
        val sections = listOf(
            presentation("deck"),
            document("b"),
            folder("work"),
            document("a"),
        ).toSections()

        assertEquals(
            listOf(
                NotesSectionType.FOLDERS to listOf("work"),
                NotesSectionType.DOCUMENTS to listOf("b", "a"),
                NotesSectionType.PRESENTATIONS to listOf("deck"),
            ),
            sections.map { section -> section.type to section.items.map { it.documentId } }
        )
        assertEquals(listOf(0, 1, 3), sections.map { it.startPosition })
    }

    @Test
    fun `empty sections are left out`() {
        assertEquals(
            listOf(NotesSectionType.DOCUMENTS),
            listOf(document("a")).toSections().map { it.type }
        )
        assertEquals(emptyList(), emptyList<MenuItemUi>().toSections())
    }

    private fun folder(id: String) = MenuItemUi.FolderUi(documentId = id, title = id)

    private fun document(id: String) = MenuItemUi.DocumentUi(
        documentId = id,
        title = id,
        selected = false,
        isFavorite = false,
        lastEdit = "",
        parentId = "root",
        preview = emptyList(),
        highlighted = false,
        isSynced = true
    )

    private fun presentation(id: String) = MenuItemUi.PresentationUi(
        documentId = id,
        title = id,
        selected = false,
        isFavorite = false,
        parentId = "root",
        url = "https://example.com/$id",
        workspaceId = "workspace"
    )
}
