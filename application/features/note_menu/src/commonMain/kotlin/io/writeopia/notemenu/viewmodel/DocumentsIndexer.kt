@file:OptIn(ExperimentalTime::class)

package io.writeopia.notemenu.viewmodel

import io.writeopia.ai.AiClients
import io.writeopia.ai.ResolvedAi
import io.writeopia.auth.core.manager.AuthRepository
import io.writeopia.core.folders.api.DocumentsApi
import io.writeopia.core.folders.repository.folder.NotesUseCase
import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.models.link.DocumentLink
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.models.story.Tag
import io.writeopia.sdk.models.story.TagInfo
import io.writeopia.sdk.models.user.Tier
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.sdk.models.workspace.Workspace
import io.writeopia.sdk.utils.iterables.Rank
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * Writes an index of some documents: a new document with one card per document (a
 * `DOCUMENT_CARD` step, which opens it when clicked), like the index Claude Code writes with
 * `[title](writeopia://document/<id>)` lines.
 *
 * The AI the user selected (local or cloud, see [AiClients]) groups the documents into sections,
 * writes a short introduction and a short paragraph about each document, shown under its card;
 * the cards are made here, so a document can't be left out nor linked twice. When no AI answers, or its answer can't be read,
 * the index is still written: one card per document, by title.
 */
internal class DocumentsIndexer(
    private val notesUseCase: NotesUseCase,
    private val authRepository: AuthRepository,
    private val documentsApi: DocumentsApi,
    private val aiClients: AiClients?,
    private val clock: Clock = Clock.System,
) {

    /** Indexes the documents right inside [folderId], writing the index in that folder. */
    suspend fun indexFolder(folderId: String, workspaceId: String, userId: String): Result<Document> {
        val folderTitle = notesUseCase.getFolderById(folderId)?.title?.trim()?.ifEmpty { null }
        val documents = notesUseCase.loadDocumentsInFolder(folderId, workspaceId)

        return index(documents, folderId, folderTitle, workspaceId, userId)
    }

    /** Indexes the documents of [documentIds], writing the index in [targetFolderId]. */
    suspend fun indexDocuments(
        documentIds: List<String>,
        targetFolderId: String,
        workspaceId: String,
        userId: String,
    ): Result<Document> {
        val documents = notesUseCase.loadDocumentsByIds(documentIds, workspaceId)

        return index(documents, targetFolderId, null, workspaceId, userId)
    }

    private suspend fun index(
        documents: List<Document>,
        targetFolderId: String,
        folderTitle: String?,
        workspaceId: String,
        userId: String,
    ): Result<Document> {
        val excerptLength = IndexEntry.excerptLength(documents.size)
        val entries = documents.map { document -> IndexEntry.of(document, excerptLength) }
        if (entries.isEmpty()) return Result.failure(Exception("There are no documents to index"))

        val plan = askAi(entries, folderTitle, userId) ?: IndexPlan.plain(entries)
        val index = IndexDocument.build(
            plan = plan,
            entries = entries,
            fallbackTitle = folderTitle?.let { "Index: $it" } ?: "Index",
            parentId = targetFolderId,
            workspaceId = workspaceId,
            now = clock.now(),
        )

        notesUseCase.saveDocumentDb(index)
        syncToBackend(index, workspaceId)

        return Result.success(index)
    }

    /** The AI's grouping of [entries], or null when no AI answered something readable. */
    private suspend fun askAi(entries: List<IndexEntry>, folderTitle: String?, userId: String): IndexPlan? {
        val prompt = IndexPrompt.build(entries, folderTitle)

        val answer = try {
            when (val ai = aiClients?.resolve(userId)) {
                is ResolvedAi.Local -> ai.repository.generateReply(ai.model, prompt, ai.url)
                is ResolvedAi.Cloud -> when (val result = ai.repository?.generate(prompt)) {
                    is ResultData.Complete -> result.data.response
                    else -> null
                }

                null -> null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        return answer?.let { text -> IndexPlan.parse(text, entries.size) }
    }

    private suspend fun syncToBackend(document: Document, workspaceId: String) {
        if (!authRepository.isLoggedIn()) return
        if (authRepository.getUser().tier != Tier.PREMIUM) return
        if (workspaceId == Workspace.disconnectedWorkspace().id) return

        documentsApi.sendDocuments(documents = listOf(document), workspaceId = workspaceId)
    }
}

/** A document to index: what the AI reads of it, and what its card shows. */
internal data class IndexEntry(val id: String, val title: String, val excerpt: String) {

    companion object {
        private const val MAX_EXCERPT = 1_200
        private const val MIN_EXCERPT = 200

        /** All the excerpts together stay near this size, so a big folder still fits a prompt. */
        private const val PROMPT_BUDGET = 40_000

        /** How much of each of [count] documents the AI reads to describe it. */
        fun excerptLength(count: Int): Int =
            (PROMPT_BUDGET / count.coerceAtLeast(1)).coerceIn(MIN_EXCERPT, MAX_EXCERPT)

        fun of(document: Document, excerptLength: Int = MAX_EXCERPT): IndexEntry {
            val text = document.content.entries
                .sortedBy { (position, _) -> position }
                .map { (_, step) -> step }
                .filter { step -> step.type != StoryTypes.TITLE.type }
                .mapNotNull { step -> step.text?.trim()?.ifEmpty { null } }
                .joinToString(" ")

            return IndexEntry(
                id = document.id,
                title = document.title.trim().ifEmpty { "Untitled" },
                excerpt = text.take(excerptLength),
            )
        }
    }
}

/** How the index is laid out: its title, an introduction, and the documents of each section. */
internal data class IndexPlan(
    val title: String?,
    val intro: String?,
    /** The sections in order; a section without heading shows its cards alone. */
    val sections: List<Section>,
    /** What the AI wrote about each document, shown under its card, by index into the entries. */
    val descriptions: Map<Int, String> = emptyMap(),
) {
    /** [documents] are indexes into the list of entries. */
    data class Section(val heading: String?, val documents: List<Int>)

    companion object {
        private const val MAX_TITLE = 80
        private const val MAX_HEADING = 80
        private const val MAX_INTRO = 600
        private const val MAX_DESCRIPTION = 400
        private const val OTHERS_HEADING = "Other documents"

        private val json = Json { isLenient = true }

        /** One section with every document, by title: the index written without the AI. */
        fun plain(entries: List<IndexEntry>): IndexPlan =
            IndexPlan(
                title = null,
                intro = null,
                sections = listOf(
                    Section(
                        heading = null,
                        documents = entries.indices.sortedBy { i -> entries[i].title.lowercase() }
                    )
                ),
            )

        /**
         * Reads the AI's answer for [count] documents, numbered from 1 in the prompt. Unknown
         * numbers and repeats are dropped, and the documents the AI forgot go to a last section,
         * so every document gets exactly one card. Null when the answer holds no usable JSON.
         */
        fun parse(answer: String, count: Int): IndexPlan? {
            val start = answer.indexOf('{')
            val end = answer.lastIndexOf('}')
            if (start < 0 || end <= start) return null

            val root = runCatching { json.parseToJsonElement(answer.substring(start, end + 1)) }
                .getOrNull() as? JsonObject ?: return null

            val placed = mutableSetOf<Int>()
            val descriptions = mutableMapOf<Int, String>()
            val sections = (root["sections"] as? JsonArray).orEmpty().mapNotNull { element ->
                val section = element as? JsonObject ?: return@mapNotNull null
                // A document comes as {"number": 1, "description": "..."}, or as its number alone.
                val documents = (section["documents"] as? JsonArray).orEmpty().mapNotNull { document ->
                    val described = document as? JsonObject
                    val number = (described?.get("number") ?: document).asNumber()
                        ?: return@mapNotNull null
                    val i = number - 1
                    if (i !in 0 until count || !placed.add(i)) return@mapNotNull null

                    described?.text("description", MAX_DESCRIPTION)?.let { text -> descriptions[i] = text }
                    i
                }

                if (documents.isEmpty()) {
                    null
                } else {
                    Section(section.text("heading", MAX_HEADING), documents)
                }
            }

            if (sections.isEmpty()) return null

            val forgotten = (0 until count).filterNot(placed::contains)
            val allSections = if (forgotten.isEmpty()) {
                sections
            } else {
                sections + Section(OTHERS_HEADING, forgotten)
            }

            return IndexPlan(
                title = root.text("title", MAX_TITLE),
                intro = root.text("intro", MAX_INTRO),
                sections = allSections,
                descriptions = descriptions,
            )
        }

        private fun JsonObject.text(key: String, max: Int): String? =
            (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?.lines()?.joinToString(" ") { line -> line.trim() }
                ?.trim()
                ?.trimStart('#', ' ')
                ?.take(max)
                ?.ifEmpty { null }

        // Models write the numbers as numbers or as strings ("3"), both are taken.
        private fun kotlinx.serialization.json.JsonElement.asNumber(): Int? =
            (this as? JsonPrimitive)?.jsonPrimitive?.contentOrNull?.trim()?.toIntOrNull()
    }
}

/** The request to the AI: the documents numbered from 1, and the JSON it must answer. */
internal object IndexPrompt {

    fun build(entries: List<IndexEntry>, folderTitle: String?): String = buildString {
        append("You are organizing an index of ${entries.size} documents")
        if (folderTitle != null) append(" from the folder \"$folderTitle\"")
        appendLine(".")
        appendLine(
            "Group the documents into sections by topic, at most 8 sections, in a sensible " +
                "reading order. Every document must appear in exactly one section. Give each " +
                "section a short heading. For every document, write a description of one or two " +
                "sentences saying what it is about and what the reader finds in it, taken from " +
                "its content and not only its title. Write a title for the index and an " +
                "introduction of one or two sentences describing what the documents cover " +
                "together. Detect the language of the documents and write the title, the " +
                "headings, the descriptions and the introduction in it."
        )
        appendLine(
            "Answer only with JSON, no other text, in this form: " +
                "{\"title\": \"...\", \"intro\": \"...\", \"sections\": [{\"heading\": \"...\", " +
                "\"documents\": [{\"number\": 1, \"description\": \"...\"}, " +
                "{\"number\": 3, \"description\": \"...\"}]}]}. " +
                "The documents are referred to by their numbers."
        )
        appendLine()
        appendLine("Documents:")
        entries.forEachIndexed { i, entry ->
            append(i + 1).append(". ").appendLine(entry.title)
            if (entry.excerpt.isNotEmpty()) appendLine("   ${entry.excerpt}")
        }
    }
}

/** Turns an [IndexPlan] into the index document. */
internal object IndexDocument {

    fun build(
        plan: IndexPlan,
        entries: List<IndexEntry>,
        fallbackTitle: String,
        parentId: String,
        workspaceId: String,
        now: kotlin.time.Instant,
    ): Document {
        val title = plan.title ?: fallbackTitle

        val steps = buildList {
            add(StoryStep(type = StoryTypes.TITLE.type, text = title))
            plan.intro?.let { intro -> add(StoryStep(type = StoryTypes.TEXT.type, text = intro)) }

            plan.sections.forEach { section ->
                section.heading?.let { heading ->
                    add(
                        StoryStep(
                            type = StoryTypes.TEXT.type,
                            text = heading,
                            tags = setOf(TagInfo(Tag.H2)),
                        )
                    )
                }

                section.documents.forEach { i ->
                    val entry = entries[i]
                    add(
                        StoryStep(
                            type = StoryTypes.DOCUMENT_CARD.type,
                            text = entry.title,
                            documentLink = DocumentLink(entry.id, entry.title),
                        )
                    )

                    plan.descriptions[i]?.let { description ->
                        add(StoryStep(type = StoryTypes.TEXT.type, text = description))
                    }
                }
            }
        }

        return Document(
            title = title,
            content = steps.mapIndexed { i, step -> Rank.at(i) to step }.toMap(),
            createdAt = now,
            lastUpdatedAt = now,
            lastSyncedAt = null,
            workspaceId = workspaceId,
            parentId = parentId,
        )
    }
}
