package io.writeopia.api.workspaceassistant

import io.writeopia.app.dto.ai.DocumentTemplate
import io.writeopia.app.dto.ai.FolderTemplate
import io.writeopia.app.dto.ai.TemplateBlock
import io.writeopia.app.dto.ai.WorkspaceStructure
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WorkspaceStructureRulesTest {

    @Test
    fun namesAreTrimmedAndEmptyOrRepeatedOnesDropped() {
        val structure = WorkspaceStructureRules.sanitize(
            WorkspaceStructure(
                folders = listOf(
                    FolderTemplate("  Work   notes "),
                    FolderTemplate(" "),
                    FolderTemplate("work notes"),
                    FolderTemplate("tutorials"),
                    FolderTemplate("x".repeat(80)),
                )
            )
        )

        assertEquals(listOf("Work notes", "x".repeat(60)), structure.folders.map { it.name })
    }

    @Test
    fun foldersStopAtThreeLevels() {
        val deep = FolderTemplate("1", folders = listOf(FolderTemplate("2", folders = listOf(FolderTemplate("3", folders = listOf(FolderTemplate("4")))))))

        val third = WorkspaceStructureRules.sanitize(WorkspaceStructure(listOf(deep)))
            .folders.single().folders.single().folders.single()

        assertEquals("3", third.name)
        assertTrue(third.folders.isEmpty())
    }

    @Test
    fun aTutorialsFolderInsideAnotherIsKept() {
        val structure = WorkspaceStructureRules.sanitize(
            WorkspaceStructure(listOf(FolderTemplate("Team", folders = listOf(FolderTemplate("Tutorials")))))
        )

        assertEquals("Tutorials", structure.folders.single().folders.single().name)
    }

    @Test
    fun foldersAndDocumentsHaveALimit() {
        val structure = WorkspaceStructureRules.sanitize(
            WorkspaceStructure(
                folders = List(40) { FolderTemplate("Folder $it") },
                documents = List(30) { DocumentTemplate("Doc $it") },
            )
        )

        assertEquals(WorkspaceStructureRules.MAX_FOLDERS, structure.folders.size)
        assertEquals(WorkspaceStructureRules.MAX_DOCUMENTS, structure.documents.size)
    }

    @Test
    fun linesOfUnknownTypeAreText_emptyBulletsGo() {
        val blocks = WorkspaceStructureRules.sanitize(
            WorkspaceStructure(
                documents = listOf(
                    DocumentTemplate(
                        "Daily",
                        listOf(
                            TemplateBlock("HEADING", "Today"),
                            TemplateBlock("quote", "Be kind"),
                            TemplateBlock("bullet", "  "),
                            TemplateBlock("text", ""),
                            TemplateBlock("check", "y".repeat(600)),
                        )
                    )
                )
            )
        ).documents.single().blocks

        assertEquals(listOf("heading", "text", "text", "check"), blocks.map { it.type })
        assertEquals(500, blocks.last().text.length)
    }
}
