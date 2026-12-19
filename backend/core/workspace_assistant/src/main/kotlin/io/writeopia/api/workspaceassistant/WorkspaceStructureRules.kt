package io.writeopia.api.workspaceassistant

import io.writeopia.app.dto.ai.DocumentTemplate
import io.writeopia.app.dto.ai.FolderTemplate
import io.writeopia.app.dto.ai.TemplateBlock
import io.writeopia.app.dto.ai.WorkspaceStructure

/**
 * What a workspace structure may hold, whoever wrote it (the model, or a client sending one back):
 * names trimmed and cut short, empty ones dropped, folders at most [MAX_DEPTH] deep, at most
 * [MAX_FOLDERS] folders and [MAX_DOCUMENTS] documents in all (first come, first kept), lines of a
 * known type. A folder the person would see twice beside the backend's own [TUTORIALS_FOLDER] is
 * dropped.
 */
object WorkspaceStructureRules {

    /** The folder the backend adds to every workspace made from an interview. */
    const val TUTORIALS_FOLDER = "Tutorials"

    const val MAX_DEPTH = 3
    const val MAX_FOLDERS = 30
    const val MAX_DOCUMENTS = 20
    const val MAX_BLOCKS = 40
    const val MAX_NAME_LENGTH = 60
    const val MAX_TEXT_LENGTH = 500

    private val blockTypes = setOf(
        TemplateBlock.TYPE_HEADING,
        TemplateBlock.TYPE_TEXT,
        TemplateBlock.TYPE_BULLET,
        TemplateBlock.TYPE_CHECK,
    )

    fun sanitize(structure: WorkspaceStructure): WorkspaceStructure {
        val budget = Budget()
        val folders = folders(structure.folders, depth = 1, budget, topLevel = true)
        val documents = documents(structure.documents, budget)
        return WorkspaceStructure(folders = folders, documents = documents)
    }

    /** Whether [structure] holds anything at all. */
    fun isEmpty(structure: WorkspaceStructure): Boolean =
        structure.folders.isEmpty() && structure.documents.isEmpty()

    private class Budget(var folders: Int = 0, var documents: Int = 0)

    private fun folders(
        folders: List<FolderTemplate>,
        depth: Int,
        budget: Budget,
        topLevel: Boolean = false,
    ): List<FolderTemplate> {
        if (depth > MAX_DEPTH) return emptyList()
        val seen = mutableSetOf<String>()

        return folders.mapNotNull { folder ->
            val name = name(folder.name) ?: return@mapNotNull null
            val key = name.lowercase()
            if (topLevel && key == TUTORIALS_FOLDER.lowercase()) return@mapNotNull null
            if (!seen.add(key) || budget.folders >= MAX_FOLDERS) return@mapNotNull null
            budget.folders++

            FolderTemplate(
                name = name,
                folders = folders(folder.folders, depth + 1, budget),
                documents = documents(folder.documents, budget),
            )
        }
    }

    private fun documents(documents: List<DocumentTemplate>, budget: Budget): List<DocumentTemplate> =
        documents.mapNotNull { document ->
            val title = name(document.title) ?: return@mapNotNull null
            if (budget.documents >= MAX_DOCUMENTS) return@mapNotNull null
            budget.documents++

            DocumentTemplate(title = title, blocks = blocks(document.blocks))
        }

    private fun blocks(blocks: List<TemplateBlock>): List<TemplateBlock> =
        blocks.asSequence()
            .map { block ->
                val type = block.type.trim().lowercase().takeIf { it in blockTypes } ?: TemplateBlock.TYPE_TEXT
                TemplateBlock(type = type, text = block.text.trim().take(MAX_TEXT_LENGTH))
            }
            // An empty line is a pause in a text; an empty bullet or heading is nothing.
            .filter { it.text.isNotEmpty() || it.type == TemplateBlock.TYPE_TEXT }
            .take(MAX_BLOCKS)
            .toList()

    private fun name(raw: String): String? =
        raw.replace(Regex("\\s+"), " ").trim().take(MAX_NAME_LENGTH).trim().takeIf { it.isNotEmpty() }
}
