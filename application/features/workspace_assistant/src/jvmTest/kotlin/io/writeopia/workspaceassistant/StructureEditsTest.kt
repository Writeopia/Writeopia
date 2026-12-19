package io.writeopia.workspaceassistant

import io.writeopia.app.dto.ai.DocumentTemplate
import io.writeopia.app.dto.ai.FolderTemplate
import io.writeopia.app.dto.ai.WorkspaceStructure
import kotlin.test.Test
import kotlin.test.assertEquals

class StructureEditsTest {
    private val structure = WorkspaceStructure(
        folders = listOf(
            FolderTemplate(
                "Projects",
                folders = listOf(FolderTemplate("Active"), FolderTemplate("Archive")),
                documents = listOf(DocumentTemplate("Brief")),
            ),
            FolderTemplate("Meetings"),
        ),
        documents = listOf(DocumentTemplate("Inbox")),
    )

    @Test
    fun aTopLevelFolderGoesWithEverythingInside() {
        assertEquals(
            WorkspaceStructure(folders = listOf(FolderTemplate("Meetings")), documents = listOf(DocumentTemplate("Inbox"))),
            structure.withoutFolder(listOf(0))
        )
    }

    @Test
    fun aSubfolderGoesAndItsParentStays() {
        val result = structure.withoutFolder(listOf(0, 1))

        assertEquals(listOf("Active"), result.folders[0].folders.map { it.name })
        assertEquals(listOf("Brief"), result.folders[0].documents.map { it.title })
        assertEquals(listOf("Projects", "Meetings"), result.folders.map { it.name })
    }

    @Test
    fun aPathThatLeadsNowhereChangesNothing() {
        assertEquals(structure, structure.withoutFolder(listOf(5)))
        assertEquals(structure, structure.withoutFolder(listOf(1, 0)))
        assertEquals(structure, structure.withoutFolder(emptyList()))
    }

    @Test
    fun aDocumentInAFolderGoesAndTheFolderStays() {
        val result = structure.withoutDocument(listOf(0), 0)

        assertEquals(emptyList(), result.folders[0].documents)
        assertEquals(listOf("Active", "Archive"), result.folders[0].folders.map { it.name })
        assertEquals(listOf("Inbox"), result.documents.map { it.title })
    }

    @Test
    fun aDocumentOutsideAnyFolderGoes() {
        assertEquals(structure.copy(documents = emptyList()), structure.withoutDocument(emptyList(), 0))
    }

    @Test
    fun aDocumentThatIsNotThereChangesNothing() {
        assertEquals(structure, structure.withoutDocument(emptyList(), 3))
        assertEquals(structure, structure.withoutDocument(listOf(1), 0))
        assertEquals(structure, structure.withoutDocument(listOf(0, 4), 0))
    }
}
