package io.writeopia.claudecode.mcp

import io.writeopia.claudecode.markdown.LiveMarkdown

/** A document as Claude Code sees it in a folder listing. */
data class LiveDocument(val id: String, val title: String)

/**
 * The answer of list_documents: the documents of one folder, by title, each with its
 * document_id, and how to link to one. Mirrored word for word by `DocumentList.swift`.
 */
object DocumentList {
    fun describe(folder: LiveFolder?, documents: List<LiveDocument>): String {
        val place = if (folder == null) "the top level" else "\"${folder.name}\" (folder_id: ${folder.id})"
        if (documents.isEmpty()) return "Writeopia has no documents in $place."

        val lines = documents
            .map { document -> document.copy(title = document.title.trim().ifEmpty { "Untitled" }) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            .joinToString("\n") { document -> "- ${document.title} (document_id: ${document.id})" }

        return "Documents in $place (${documents.size}):\n$lines\n\n" +
            "To link to one, write a line holding only [its title](${LiveMarkdown.DOCUMENT_LINK_PREFIX}<document_id>)."
    }
}
