@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.workspaceassistant

import io.writeopia.app.dto.ai.DocumentTemplate
import io.writeopia.app.dto.ai.FolderTemplate
import io.writeopia.app.dto.ai.TemplateBlock
import io.writeopia.app.dto.ai.WorkspaceStructure
import io.writeopia.sdk.models.document.Folder
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.models.story.Tag
import io.writeopia.sdk.utils.iterables.Rank
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

class WorkspaceStructureBuilderTest {

    private val now = Instant.fromEpochMilliseconds(1_000)

    @Test
    fun foldersSitUnderTheirParentsAndDocumentsInTheirFolder() {
        var id = 0
        val built = WorkspaceStructureBuilder.build(
            WorkspaceStructure(
                folders = listOf(
                    FolderTemplate(
                        "Projects",
                        folders = listOf(FolderTemplate("Archive")),
                        documents = listOf(
                            DocumentTemplate(
                                "Project brief",
                                listOf(
                                    TemplateBlock("heading", "Goal"),
                                    TemplateBlock("text", "What we want"),
                                    TemplateBlock("bullet", "Risk"),
                                    TemplateBlock("check", "Kick-off"),
                                )
                            )
                        )
                    )
                ),
                documents = listOf(DocumentTemplate("Inbox")),
            ),
            workspaceId = "ws",
            now = now,
            newId = { "id${id++}" },
        )

        val projects = built.folders.first()
        val archive = built.folders.last()
        assertEquals(listOf("Projects", "Archive"), built.folders.map { it.title })
        assertEquals(Folder.ROOT_PATH, projects.parentId)
        assertEquals(projects.id, archive.parentId)
        assertTrue(built.folders.all { it.workspaceId == "ws" })

        val brief = built.documents.first { it.title == "Project brief" }
        assertEquals(projects.id, brief.parentId)
        assertEquals(Folder.ROOT_PATH, built.documents.first { it.title == "Inbox" }.parentId)

        val steps = brief.content.toSortedMap().values.toList()
        assertEquals(List(5) { Rank.at(it) }, brief.content.keys.sorted())
        assertEquals(StoryTypes.TITLE.type, steps[0].type)
        assertEquals("Project brief", steps[0].text)
        assertEquals(setOf(Tag.H2), steps[1].tags.map { it.tag }.toSet())
        assertEquals(StoryTypes.TEXT.type, steps[2].type)
        assertEquals(StoryTypes.UNORDERED_LIST_ITEM.type, steps[3].type)
        assertEquals(StoryTypes.CHECK_ITEM.type, steps[4].type)
        assertEquals(false, steps[4].checked)
        // Stamped, so the step sync sends them.
        assertTrue(steps.all { it.lastUpdatedAt == now.toEpochMilliseconds() })
    }
}
