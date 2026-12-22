@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.workspaceassistant

import io.writeopia.app.dto.ai.DocumentTemplate
import io.writeopia.app.dto.ai.FolderTemplate
import io.writeopia.app.dto.ai.TemplateBlock
import io.writeopia.app.dto.ai.WorkspaceStructure
import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.models.document.Folder
import io.writeopia.sdk.models.id.GenerateId
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.models.story.Tag
import io.writeopia.sdk.models.story.TagInfo
import io.writeopia.sdk.utils.iterables.Rank
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** The folders and documents of a workspace, ready to be saved, parents before children. */
data class BuiltWorkspace(
    val folders: List<Folder>,
    val documents: List<Document>,
)

/**
 * Turns a [WorkspaceStructure] into the folders and documents of the workspace [workspaceId]:
 * new ids, each folder under its parent (the top level under [Folder.ROOT_PATH]), each document a
 * title step and its lines at the ranks of 0, 1, 2... Template lines: `heading` is a text in H2,
 * `bullet` a list item, `check` an unchecked item, `text` a paragraph.
 */
object WorkspaceStructureBuilder {

    fun build(
        structure: WorkspaceStructure,
        workspaceId: String,
        now: Instant,
        newId: () -> String = GenerateId::generate,
    ): BuiltWorkspace {
        val folders = mutableListOf<Folder>()
        val documents = mutableListOf<Document>()

        fun addFolder(template: FolderTemplate, parentId: String) {
            val id = newId()
            folders += Folder(
                id = id,
                parentId = parentId,
                title = template.name,
                createdAt = now,
                lastUpdatedAt = now,
                workspaceId = workspaceId,
                itemCount = (template.folders.size + template.documents.size).toLong(),
                lastSyncedAt = now,
            )
            template.documents.forEach { document -> documents += document(document, id, workspaceId, now, newId) }
            template.folders.forEach { child -> addFolder(child, id) }
        }

        structure.folders.forEach { folder -> addFolder(folder, Folder.ROOT_PATH) }
        structure.documents.forEach { document ->
            documents += document(document, Folder.ROOT_PATH, workspaceId, now, newId)
        }

        return BuiltWorkspace(folders, documents)
    }

    /** The folder the tutorials go in, at the top of the workspace. */
    fun tutorialsFolder(workspaceId: String, now: Instant, id: String = GenerateId.generate()): Folder =
        Folder(
            id = id,
            parentId = Folder.ROOT_PATH,
            title = WorkspaceStructureRules.TUTORIALS_FOLDER,
            createdAt = now,
            lastUpdatedAt = now,
            workspaceId = workspaceId,
            itemCount = 0,
            lastSyncedAt = now,
        )

    private fun document(
        template: DocumentTemplate,
        parentId: String,
        workspaceId: String,
        now: Instant,
        newId: () -> String,
    ): Document {
        val steps = listOf(StoryStep(id = newId(), localId = newId(), type = StoryTypes.TITLE.type, text = template.title)) +
            template.blocks.map { block -> step(block, newId) }
        // Stamped, so the step sync (last_updated_at > ?) sends them like any other step.
        val stamped = steps.map { it.copy(lastUpdatedAt = now.toEpochMilliseconds()) }

        return Document(
            id = newId(),
            title = template.title,
            content = stamped.mapIndexed { index, step -> Rank.at(index) to step }.toMap().toSortedMap(),
            createdAt = now,
            lastUpdatedAt = now,
            lastSyncedAt = now,
            workspaceId = workspaceId,
            parentId = parentId,
        )
    }

    private fun step(block: TemplateBlock, newId: () -> String): StoryStep =
        when (block.type) {
            TemplateBlock.TYPE_HEADING -> StoryStep(
                id = newId(),
                localId = newId(),
                type = StoryTypes.TEXT.type,
                text = block.text,
                tags = setOf(TagInfo(Tag.H2)),
            )
            TemplateBlock.TYPE_BULLET -> StoryStep(
                id = newId(),
                localId = newId(),
                type = StoryTypes.UNORDERED_LIST_ITEM.type,
                text = block.text,
            )
            TemplateBlock.TYPE_CHECK -> StoryStep(
                id = newId(),
                localId = newId(),
                type = StoryTypes.CHECK_ITEM.type,
                text = block.text,
                checked = false,
            )
            else -> StoryStep(id = newId(), localId = newId(), type = StoryTypes.TEXT.type, text = block.text)
        }
}
