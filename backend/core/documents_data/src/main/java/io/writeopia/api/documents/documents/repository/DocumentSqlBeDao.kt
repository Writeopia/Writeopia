@file:OptIn(ExperimentalTime::class)

package io.writeopia.api.documents.documents.repository

import io.writeopia.sdk.utils.iterables.Rank
import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.models.document.DocumentTag
import io.writeopia.sdk.models.document.Folder
import io.writeopia.sdk.models.document.MenuItem
import io.writeopia.sdk.models.extensions.sortWithOrderBy
import io.writeopia.sdk.models.link.DocumentLink
import io.writeopia.sdk.models.sorting.OrderBy
import io.writeopia.sdk.models.span.SpanInfo
import io.writeopia.sdk.models.story.Decoration
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.models.story.TagInfo
import io.writeopia.sdk.search.DocumentSearch
import io.writeopia.sql.DocumentEntityQueries
import io.writeopia.sql.DocumentTagEntityQueries
import io.writeopia.sql.DocumentTagLinkEntityQueries
import io.writeopia.sql.Document_tag_entity
import io.writeopia.sql.FolderEntityQueries
import io.writeopia.sql.Folder_entity
import io.writeopia.sql.StoryStepEntityQueries
import io.writeopia.databse.tombstone.StoryStepTombstoneStore
import io.writeopia.sql.Story_step_entity
import io.writeopia.sql.UserFavoriteEntityQueries
import java.math.BigDecimal
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** How many ids go in one query: PostgreSQL limits the parameters of a statement. */
private const val ID_BATCH = 1_000

class DocumentSqlBeDao(
    private val documentQueries: DocumentEntityQueries?,
    private val storyStepQueries: StoryStepEntityQueries?,
    private val foldersQueries: FolderEntityQueries?,
    private val userFavoriteQueries: UserFavoriteEntityQueries? = null,
    private val documentTagQueries: DocumentTagEntityQueries? = null,
    private val documentTagLinkQueries: DocumentTagLinkEntityQueries? = null,
    private val tombstones: StoryStepTombstoneStore? = null,
) : DocumentSearch {

    override suspend fun search(query: String, workspaceId: String): List<Document> =
        documentQueries?.query(query, workspaceId)
            ?.executeAsList()
            ?.map { entity ->
                Document(
                    id = entity.id,
                    title = entity.title,
                    createdAt = Instant.fromEpochMilliseconds(entity.created_at),
                    lastUpdatedAt = Instant.fromEpochMilliseconds(entity.last_updated_at),
                    lastSyncedAt = Instant.fromEpochMilliseconds(entity.last_synced),
                    workspaceId = entity.workspace_id,
                    favorite = entity.favorite,
                    parentId = entity.parent_document_id,
                    icon = entity.icon?.let { MenuItem.Icon(it, entity.icon_tint) },
                    isLocked = entity.is_locked,
                )
            } ?: emptyList()

    override suspend fun getLastUpdatedAt(userId: String): List<Document> =
        documentQueries?.selectLastUpdatedAt()
            ?.executeAsList()
            ?.map { entity ->
                Document(
                    id = entity.id,
                    title = entity.title,
                    createdAt = Instant.fromEpochMilliseconds(entity.created_at),
                    lastUpdatedAt = Instant.fromEpochMilliseconds(entity.last_updated_at),
                    lastSyncedAt = Instant.fromEpochMilliseconds(entity.last_synced),
                    workspaceId = entity.workspace_id,
                    favorite = entity.favorite,
                    parentId = entity.parent_document_id,
                    icon = entity.icon?.let { MenuItem.Icon(it, entity.icon_tint) },
                    isLocked = entity.is_locked
                )
            } ?: emptyList()

    /**
     * Saves the document row and the steps it carries. The steps already stored are kept: a
     * step is written only when it is newer than the stored copy (or the copy has no time),
     * a step deleted at some point is never written back, and a step absent from [document]
     * is left alone. Deleting steps is the step sync's job, through the tombstones.
     *
     * Ids come from the clients, so nothing of another workspace is written: neither its
     * document nor its steps, even when they come inside a document of this one.
     *
     * @return true when the document was written, false when its id is another workspace's.
     */
    fun insertDocumentWithContent(document: Document): Boolean {
        val queries = documentQueries ?: return false

        return queries.transactionWithResult {
            if (documentIdsOfOtherWorkspaces(listOf(document.id), document.workspaceId).isNotEmpty()) {
                return@transactionWithResult false
            }

            val stored = storyStepQueries?.selectTimestampsByDocumentId(document.id)
                ?.executeAsList()
                ?.associate { row -> row.id to row.last_updated_at }
                ?: emptyMap()
            val tombstoned = tombstones?.tombstonedAmong(document.content.values.flatMap { step -> step.allIds() }, document.workspaceId)
                ?: emptySet()
            val foreign = stepIdsOfOtherWorkspaces(
                document.content.values.flatMap { step -> step.allIds() + step.allParentIds() },
                document.workspaceId
            )

            // Each step at its position: the key is the position, never the index in the map
            document.content.forEach { (position, storyStep) ->
                if (storyStep.id in tombstoned) return@forEach
                if (!storyStep.isNewerThan(stored[storyStep.id], stored.containsKey(storyStep.id))) return@forEach
                if ((storyStep.allIds() + storyStep.allParentIds()).any { id -> id in foreign }) return@forEach
                insertStoryStep(storyStep, position, document.id)
            }

            replaceTagLinks(document)
            insertDocument(document)
            true
        }
    }

    /** Which of [ids] are documents of another workspace than [workspaceId], deleted ones included. */
    fun documentIdsOfOtherWorkspaces(ids: Collection<String>, workspaceId: String): Set<String> {
        val queries = documentQueries ?: return emptySet()
        return ids.distinct().chunked(ID_BATCH)
            .flatMap { batch -> queries.selectIdsOfOtherWorkspaces(batch, workspaceId).executeAsList() }
            .toSet()
    }

    /** Which of [ids] are steps of the documents of another workspace than [workspaceId]. */
    fun stepIdsOfOtherWorkspaces(ids: Collection<String>, workspaceId: String): Set<String> {
        val queries = storyStepQueries ?: return emptySet()
        return ids.distinct().chunked(ID_BATCH)
            .flatMap { batch -> queries.selectIdsOfOtherWorkspaces(batch, workspaceId).executeAsList() }
            .toSet()
    }

    /** A step wins over the stored copy when there is none, when the copy has no time, or when it is newer. */
    private fun StoryStep.isNewerThan(storedTimestamp: Long?, stored: Boolean): Boolean =
        !stored || storedTimestamp == null || (lastUpdatedAt ?: 0L) >= storedTimestamp

    private fun StoryStep.allIds(): List<String> = listOf(id) + steps.flatMap { child -> child.allIds() }

    private fun StoryStep.allParentIds(): List<String> =
        listOfNotNull(parentId) + steps.flatMap { child -> child.allParentIds() }

    /** The document of each of [stepIds], for the ones that exist. */
    fun storyStepDocumentIds(stepIds: Collection<String>): Map<String, String> {
        if (stepIds.isEmpty()) return emptyMap()
        return storyStepQueries?.selectDocumentIdsByIds(stepIds.distinct())
            ?.executeAsList()
            ?.associate { row -> row.id to row.document_id }
            ?: emptyMap()
    }

    /** Deletes [stepIds] where they belong to a document of [workspaceId]. */
    fun deleteStoryStepsByIdsForWorkspace(stepIds: Collection<String>, workspaceId: String) {
        if (stepIds.isEmpty()) return
        storyStepQueries?.deleteByIdsForWorkspace(stepIds.distinct(), workspaceId)
    }

    /** The document's tag links are replaced whole, like its story steps. */
    private fun replaceTagLinks(document: Document) {
        val linkQueries = documentTagLinkQueries ?: return

        linkQueries.deleteByDocumentId(document.id)
        document.tagIds.forEach { tagId ->
            linkQueries.insert(document_id = document.id, tag_id = tagId, workspace_id = document.workspaceId)
        }
    }

    /** The [documents] with their tag ids, read in one query for all of them. */
    private fun attachTagIds(documents: List<Document>): List<Document> {
        val linkQueries = documentTagLinkQueries ?: return documents
        if (documents.isEmpty()) return documents

        val tagIdsByDocument = linkQueries.selectByDocumentIds(documents.map { it.id })
            .executeAsList()
            .groupBy({ it.document_id }, { it.tag_id })

        return documents.map { document ->
            val tagIds = tagIdsByDocument[document.id]
            if (tagIds.isNullOrEmpty()) document else document.copy(tagIds = tagIds.toSet())
        }
    }

    /** @return true when the tag was written, false when its id is another workspace's. */
    fun insertDocumentTag(tag: DocumentTag): Boolean {
        val queries = documentTagQueries ?: return false

        return queries.transactionWithResult {
            if (queries.isOfOtherWorkspace(tag.id, tag.workspaceId).executeAsOne() > 0L) {
                false
            } else {
                queries.insert(
                    id = tag.id,
                    workspace_id = tag.workspaceId,
                    name = tag.name,
                    description = tag.description,
                    created_at = tag.createdAt.toEpochMilliseconds(),
                    last_updated_at = tag.lastUpdatedAt.toEpochMilliseconds(),
                    deleted = tag.deleted,
                )
                true
            }
        }
    }

    /** The whole catalogue of the workspace, tombstones included. */
    fun loadDocumentTagsByWorkspaceId(workspaceId: String): List<DocumentTag> =
        documentTagQueries?.selectByWorkspace(workspaceId)
            ?.executeAsList()
            ?.map { it.toModel() }
            ?: emptyList()

    private fun Document_tag_entity.toModel(): DocumentTag =
        DocumentTag(
            id = id,
            workspaceId = workspace_id,
            name = name,
            description = description,
            createdAt = Instant.fromEpochMilliseconds(created_at),
            lastUpdatedAt = Instant.fromEpochMilliseconds(last_updated_at),
            lastSyncedAt = Instant.fromEpochMilliseconds(last_updated_at),
            deleted = deleted,
        )

    private fun insertDocument(document: Document) {
        documentQueries?.insert(
            id = document.id,
            title = document.title,
            created_at = document.createdAt.toEpochMilliseconds(),
            last_updated_at = document.lastUpdatedAt.toEpochMilliseconds(),
            last_synced = document.lastUpdatedAt.toEpochMilliseconds(),
            workspace_id = document.workspaceId,
            favorite = document.favorite,
            parent_document_id = document.parentId,
            icon = document.icon?.label,
            icon_tint = document.icon?.tint,
            is_locked = document.isLocked,
            company_id = "",
            deleted = document.deleted,
            published = document.published
        )
    }

    private fun insertStoryStep(storyStep: io.writeopia.sdk.models.story.StoryStep, position: String, documentId: String) {
        storyStep.run {
            storyStepQueries?.insert(
                id = id,
                local_id = localId,
                type = type.number,
                parent_id = parentId,
                url = url,
                path = path,
                text = text,
                checked = checked ?: false,
                position = position,
                document_id = documentId,
                is_group = isGroup,
                has_inner_steps = steps.isNotEmpty(),
                background_color = decoration.backgroundColor,
                tags = tags.joinToString(separator = ",") { it.tag.label },
                spans = spans.joinToString(separator = ",") { it.toText() },
                link_to_document = documentLink?.id,
                last_updated_at = lastUpdatedAt,
                depth = StoryStep.clampDepth(depth)
            )

            // Recursively save nested steps with parent_id set to this step's id
            steps.forEachIndexed { index, childStep ->
                val childWithParent = childStep.copy(parentId = id)
                insertStoryStep(childWithParent, Rank.at(index), documentId)
            }
        }
    }

    /**
     * Recursively loads child steps for a given parent step ID.
     */
    private fun loadChildSteps(parentId: String): List<StoryStep> {
        return storyStepQueries?.selectByParentId(parentId)
            ?.executeAsList()
            ?.map { entity -> entity.toStoryStep() }
            ?: emptyList()
    }

    /** Maps a step row, loading its nested steps recursively. */
    private fun Story_step_entity.toStoryStep(): StoryStep {
        val childSteps = if (has_inner_steps) loadChildSteps(id) else emptyList()

        return StoryStep(
            id = id,
            localId = local_id,
            type = StoryTypes.storyTypeOf(type),
            parentId = parent_id,
            url = url,
            path = path,
            text = text,
            checked = checked,
            steps = childSteps,
            decoration = Decoration(
                backgroundColor = background_color,
            ),
            tags = tags
                .split(",")
                .filter { it.isNotEmpty() }
                .mapNotNull(TagInfo.Companion::fromString)
                .toSet(),
            spans = spans
                .split(",")
                .filter { it.isNotEmpty() }
                .map(SpanInfo::fromString)
                .toSet(),
            documentLink = link_to_document?.let { docId ->
                val title = documentQueries?.selectTitleByDocumentId(docId)
                    ?.executeAsOneOrNull()
                DocumentLink(docId, title)
            },
            dbPosition = position,
            lastUpdatedAt = last_updated_at,
            depth = StoryStep.clampDepth(depth)
        )
    }

    /**
     * Upserts [folder] unless a tombstone exists for its id or for its parent, or its id isn't
     * the workspace's to use: another workspace's folder, or the root, which every workspace
     * shares and has no row. Nothing is written then.
     *
     * @return true when the folder was written, false when it was dropped because it, or the
     * folder it sits in, was deleted earlier (a stale copy re-sent by another device must not
     * resurrect a folder, nor leave an orphan inside a deleted one), or because of its id.
     */
    fun insertFolder(folder: Folder): Boolean {
        val queries = foldersQueries ?: return false

        return queries.transactionWithResult {
            val parentTombstoned =
                folder.parentId != Folder.ROOT_PATH && isFolderTombstoned(folder.parentId)

            val idNotOurs = folder.id == Folder.ROOT_PATH ||
                queries.isOfOtherWorkspace(folder.id, folder.workspaceId).executeAsOne() > 0L

            if (idNotOurs || parentTombstoned || isFolderTombstoned(folder.id)) {
                false
            } else {
                queries.insert(
                    id = folder.id,
                    parent_id = folder.parentId,
                    workspace_id = folder.workspaceId,
                    title = folder.title,
                    created_at = folder.lastUpdatedAt.toEpochMilliseconds().toInt(),
                    last_updated_at = folder.lastUpdatedAt.toEpochMilliseconds(),
                    last_synced_at = folder.lastSyncedAt?.toEpochMilliseconds(),
                    favorite = folder.favorite,
                    icon = folder.icon?.label,
                    icon_tint = folder.icon?.tint
                )
                true
            }
        }
    }

    fun isFolderTombstoned(folderId: String): Boolean =
        (foldersQueries?.isTombstoned(folderId)?.executeAsOneOrNull() ?: 0L) > 0L

    fun loadDocumentById(id: String, workspaceId: String): Document? =
        documentQueries?.selectById(id, workspaceId)
            ?.executeAsOneOrNull()
            ?.let { entity ->
                Document(
                    id = entity.id,
                    title = entity.title,
                    content = emptyMap(),
                    createdAt = Instant.fromEpochMilliseconds(entity.created_at),
                    lastUpdatedAt = Instant.fromEpochMilliseconds(entity.last_updated_at),
                    lastSyncedAt = Instant.fromEpochMilliseconds(entity.last_synced),
                    workspaceId = entity.workspace_id,
                    favorite = entity.favorite,
                    parentId = entity.parent_document_id,
                    icon = entity.icon?.let {
                        MenuItem.Icon(
                            it,
                            entity.icon_tint
                        )
                    },
                    isLocked = entity.is_locked
                )
            }

    fun loadFolderById(id: String, workspaceId: String): Folder? =
        foldersQueries?.selectFolderById(id, workspaceId)
            ?.executeAsOneOrNull()
            ?.toModel(0)

    fun loadDocumentWithContentByIds(id: List<String>): List<Document> =
        attachTagIds(loadDocumentWithContentByIdsRaw(id))

    private fun loadDocumentWithContentByIdsRaw(id: List<String>): List<Document> =
        documentQueries?.selectWithContentByIds(id)
            ?.executeAsList()
            ?.groupBy { it.id }
            ?.mapNotNull { (documentId, content) ->
                content.firstOrNull()?.let { document ->
                    val innerContent = content.filter { innerContent ->
                        // Only include top-level steps (no parent_id)
                        !innerContent.id_.isNullOrEmpty() && innerContent.parent_id == null
                    }.associate { innerContent ->
                        // Load child steps if this step has nested content
                        val childSteps = if (innerContent.has_inner_steps == true) {
                            loadChildSteps(innerContent.id_!!)
                        } else {
                            emptyList()
                        }

                        val storyStep = StoryStep(
                            id = innerContent.id_!!,
                            localId = innerContent.local_id!!,
                            type = StoryTypes.storyTypeOf(innerContent.type!!),
                            parentId = innerContent.parent_id,
                            url = innerContent.url,
                            path = innerContent.path,
                            text = innerContent.text,
                            checked = innerContent.checked ?: false,
                            steps = childSteps,
                            decoration = Decoration(
                                backgroundColor = innerContent.background_color,
                            ),
                            tags = innerContent.tags
                                ?.split(",")
                                ?.filter { it.isNotEmpty() }
                                ?.mapNotNull(TagInfo.Companion::fromString)
                                ?.toSet()
                                ?: emptySet(),
                            spans = innerContent.spans
                                ?.split(",")
                                ?.filter { it.isNotEmpty() }
                                ?.map(SpanInfo::fromString)
                                ?.toSet()
                                ?: emptySet(),
                            lastUpdatedAt = innerContent.last_updated_at_,
                            depth = StoryStep.clampDepth(innerContent.depth),
                            documentLink = innerContent.link_to_document?.let { docId ->
                                val title = documentQueries.selectTitleByDocumentId(docId)
                                    .executeAsOneOrNull()
                                DocumentLink(docId, title)
                            }
                        )

                        innerContent.position!! to storyStep.copy(dbPosition = innerContent.position)
                    }

                    Document(
                        id = documentId,
                        title = document.title,
                        content = innerContent,
                        createdAt = Instant.fromEpochMilliseconds(document.created_at),
                        lastUpdatedAt = Instant.fromEpochMilliseconds(document.last_updated_at),
                        lastSyncedAt = Instant.fromEpochMilliseconds(document.last_synced),
                        workspaceId = document.workspace_id,
                        favorite = document.favorite,
                        parentId = document.parent_document_id,
                        icon = document.icon?.let {
                            MenuItem.Icon(it, document.icon_tint)
                        },
                        isLocked = document.is_locked
                    )
                }
            } ?: emptyList()

    fun loadDocumentsWithContentByUserId(orderBy: String, userId: String): List<Document> {
        return documentQueries?.selectWithContentByUserId(userId)
            ?.executeAsList()
            ?.groupBy { it.id }
            ?.mapNotNull { (documentId, content) ->
                content.firstOrNull()?.let { document ->
                    val innerContent = content.filter { innerContent ->
                        // Only include top-level steps (no parent_id)
                        !innerContent.id_.isNullOrEmpty() && innerContent.parent_id == null
                    }.associate { innerContent ->
                        // Load child steps if this step has nested content
                        val childSteps = if (innerContent.has_inner_steps == true) {
                            loadChildSteps(innerContent.id_!!)
                        } else {
                            emptyList()
                        }

                        val storyStep = StoryStep(
                            id = innerContent.id_!!,
                            localId = innerContent.local_id!!,
                            type = StoryTypes.storyTypeOf(innerContent.type!!),
                            parentId = innerContent.parent_id,
                            url = innerContent.url,
                            path = innerContent.path,
                            text = innerContent.text,
                            checked = innerContent.checked ?: false,
                            steps = childSteps,
                            decoration = Decoration(
                                backgroundColor = innerContent.background_color,
                            ),
                            tags = innerContent.tags
                                ?.split(",")
                                ?.filter { it.isNotEmpty() }
                                ?.mapNotNull(TagInfo.Companion::fromString)
                                ?.toSet()
                                ?: emptySet(),
                            spans = innerContent.spans
                                ?.split(",")
                                ?.filter { it.isNotEmpty() }
                                ?.map(SpanInfo::fromString)
                                ?.toSet()
                                ?: emptySet(),
                            lastUpdatedAt = innerContent.last_updated_at_,
                            depth = StoryStep.clampDepth(innerContent.depth),
                            documentLink = innerContent.link_to_document?.let { docId ->
                                val title = documentQueries.selectTitleByDocumentId(docId)
                                    .executeAsOneOrNull()
                                DocumentLink(docId, title)
                            }
                        )

                        innerContent.position!! to storyStep.copy(dbPosition = innerContent.position)
                    }

                    Document(
                        id = documentId,
                        title = document.title,
                        content = innerContent,
                        createdAt = Instant.fromEpochMilliseconds(document.created_at),
                        lastUpdatedAt = Instant.fromEpochMilliseconds(document.last_updated_at),
                        lastSyncedAt = Instant.fromEpochMilliseconds(document.last_synced),
                        workspaceId = document.workspace_id,
                        favorite = document.favorite,
                        parentId = document.parent_document_id,
                        icon = document.icon?.let {
                            MenuItem.Icon(it, document.icon_tint)
                        },
                        isLocked = document.is_locked
                    )
                }
            }
            ?.sortWithOrderBy(OrderBy.fromString(orderBy))
            ?: emptyList()
    }

    fun loadFavDocumentsWithContentByUserId(orderBy: String, userId: String): List<Document> {
        return documentQueries?.selectFavoritesWithContentByUserId(userId)
            ?.executeAsList()
            ?.groupBy { it.id }
            ?.mapNotNull { (documentId, content) ->
                content.firstOrNull()?.let { document ->
                    val innerContent = content.filter { innerContent ->
                        // Only include top-level steps (no parent_id)
                        !innerContent.id_.isNullOrEmpty() && innerContent.parent_id == null
                    }.associate { innerContent ->
                        // Load child steps if this step has nested content
                        val childSteps = if (innerContent.has_inner_steps == true) {
                            loadChildSteps(innerContent.id_!!)
                        } else {
                            emptyList()
                        }

                        val storyStep = StoryStep(
                            id = innerContent.id_!!,
                            localId = innerContent.local_id!!,
                            type = StoryTypes.storyTypeOf(innerContent.type!!),
                            parentId = innerContent.parent_id,
                            url = innerContent.url,
                            path = innerContent.path,
                            text = innerContent.text,
                            checked = innerContent.checked ?: false,
                            steps = childSteps,
                            decoration = Decoration(
                                backgroundColor = innerContent.background_color,
                            ),
                            tags = innerContent.tags
                                ?.split(",")
                                ?.filter { it.isNotEmpty() }
                                ?.mapNotNull(TagInfo.Companion::fromString)
                                ?.toSet()
                                ?: emptySet(),
                            spans = innerContent.spans
                                ?.split(",")
                                ?.filter { it.isNotEmpty() }
                                ?.map(SpanInfo::fromString)
                                ?.toSet()
                                ?: emptySet(),
                            lastUpdatedAt = innerContent.last_updated_at_,
                            depth = StoryStep.clampDepth(innerContent.depth),
                            documentLink = innerContent.link_to_document?.let { docId ->
                                val title = documentQueries.selectTitleByDocumentId(docId)
                                    .executeAsOneOrNull()
                                DocumentLink(docId, title)
                            }
                        )

                        innerContent.position!! to storyStep.copy(dbPosition = innerContent.position)
                    }

                    Document(
                        id = documentId,
                        title = document.title,
                        content = innerContent,
                        createdAt = Instant.fromEpochMilliseconds(document.created_at),
                        lastUpdatedAt = Instant.fromEpochMilliseconds(document.last_updated_at),
                        lastSyncedAt = Instant.fromEpochMilliseconds(document.last_synced),
                        workspaceId = document.workspace_id,
                        favorite = document.favorite,
                        parentId = document.parent_document_id,
                        icon = document.icon?.let {
                            MenuItem.Icon(it, document.icon_tint)
                        },
                        isLocked = document.is_locked
                    )
                }
            }
            ?.sortWithOrderBy(OrderBy.fromString(orderBy))
            ?: emptyList()
    }

    fun loadDocumentsWithContentByUserIdAfterTime(userId: String, time: Long): List<Document> {
        return documentQueries?.selectWithContentByUserIdAfterTime(userId, time)
            ?.executeAsList()
            ?.groupBy { it.id }
            ?.mapNotNull { (documentId, content) ->
                content.firstOrNull()?.let { document ->
                    val innerContent = content.filter { innerContent ->
                        // Only include top-level steps (no parent_id)
                        !innerContent.id_.isNullOrEmpty() && innerContent.parent_id == null
                    }.associate { innerContent ->
                        // Load child steps if this step has nested content
                        val childSteps = if (innerContent.has_inner_steps == true) {
                            loadChildSteps(innerContent.id_!!)
                        } else {
                            emptyList()
                        }

                        val storyStep = StoryStep(
                            id = innerContent.id_!!,
                            localId = innerContent.local_id!!,
                            type = StoryTypes.storyTypeOf(innerContent.type!!),
                            parentId = innerContent.parent_id,
                            url = innerContent.url,
                            path = innerContent.path,
                            text = innerContent.text,
                            checked = innerContent.checked ?: false,
                            steps = childSteps,
                            decoration = Decoration(
                                backgroundColor = innerContent.background_color,
                            ),
                            tags = innerContent.tags
                                ?.split(",")
                                ?.filter { it.isNotEmpty() }
                                ?.mapNotNull(TagInfo.Companion::fromString)
                                ?.toSet()
                                ?: emptySet(),
                            spans = innerContent.spans
                                ?.split(",")
                                ?.filter { it.isNotEmpty() }
                                ?.map(SpanInfo::fromString)
                                ?.toSet()
                                ?: emptySet(),
                            lastUpdatedAt = innerContent.last_updated_at_,
                            depth = StoryStep.clampDepth(innerContent.depth),
                            documentLink = innerContent.link_to_document?.let { docId ->
                                val title = documentQueries.selectTitleByDocumentId(docId)
                                    .executeAsOneOrNull()
                                DocumentLink(docId, title)
                            }
                        )

                        innerContent.position!! to storyStep.copy(dbPosition = innerContent.position)
                    }

                    Document(
                        id = documentId,
                        title = document.title,
                        content = innerContent,
                        createdAt = Instant.fromEpochMilliseconds(document.created_at),
                        lastUpdatedAt = Instant.fromEpochMilliseconds(document.last_updated_at),
                        lastSyncedAt = Instant.fromEpochMilliseconds(document.last_synced),
                        workspaceId = document.workspace_id,
                        favorite = document.favorite,
                        parentId = document.parent_document_id,
                        icon = document.icon?.let {
                            MenuItem.Icon(it, document.icon_tint)
                        },
                        isLocked = document.is_locked
                    )
                }
            } ?: emptyList()
    }

    fun loadDocumentsWithContentFolderIdAfterTime(folderId: String, workspaceId: String, time: Long): List<Document> =
        attachTagIds(loadDocumentsWithContentFolderIdAfterTimeRaw(folderId, workspaceId, time))

    private fun loadDocumentsWithContentFolderIdAfterTimeRaw(
        folderId: String,
        workspaceId: String,
        time: Long
    ): List<Document> {
        return documentQueries?.selectWithContentByFolderIdAfterTime(folderId, time, workspaceId)
            ?.executeAsList()
            ?.groupBy { it.id }
            ?.mapNotNull { (documentId, content) ->
                content.firstOrNull()?.let { document ->
                    val innerContent = content.filter { innerContent ->
                        // Only include top-level steps (no parent_id)
                        !innerContent.id_.isNullOrEmpty() && innerContent.parent_id == null
                    }.associate { innerContent ->
                        // Load child steps if this step has nested content
                        val childSteps = if (innerContent.has_inner_steps == true) {
                            loadChildSteps(innerContent.id_!!)
                        } else {
                            emptyList()
                        }

                        val storyStep = StoryStep(
                            id = innerContent.id_!!,
                            localId = innerContent.local_id!!,
                            type = StoryTypes.storyTypeOf(innerContent.type!!),
                            parentId = innerContent.parent_id,
                            url = innerContent.url,
                            path = innerContent.path,
                            text = innerContent.text,
                            checked = innerContent.checked ?: false,
                            steps = childSteps,
                            decoration = Decoration(
                                backgroundColor = innerContent.background_color,
                            ),
                            tags = innerContent.tags
                                ?.split(",")
                                ?.filter { it.isNotEmpty() }
                                ?.mapNotNull(TagInfo.Companion::fromString)
                                ?.toSet()
                                ?: emptySet(),
                            spans = innerContent.spans
                                ?.split(",")
                                ?.filter { it.isNotEmpty() }
                                ?.map(SpanInfo::fromString)
                                ?.toSet()
                                ?: emptySet(),
                            lastUpdatedAt = innerContent.last_updated_at_,
                            depth = StoryStep.clampDepth(innerContent.depth),
                            documentLink = innerContent.link_to_document?.let { docId ->
                                val title = documentQueries.selectTitleByDocumentId(docId)
                                    .executeAsOneOrNull()
                                DocumentLink(docId, title)
                            }
                        )

                        innerContent.position!! to storyStep.copy(dbPosition = innerContent.position)
                    }

                    Document(
                        id = documentId,
                        title = document.title,
                        content = innerContent,
                        createdAt = Instant.fromEpochMilliseconds(document.created_at),
                        lastUpdatedAt = Instant.fromEpochMilliseconds(document.last_updated_at),
                        lastSyncedAt = Instant.fromEpochMilliseconds(document.last_synced),
                        workspaceId = document.workspace_id,
                        favorite = document.favorite,
                        parentId = document.parent_document_id,
                        icon = document.icon?.let {
                            MenuItem.Icon(it, document.icon_tint)
                        },
                        isLocked = document.is_locked
                    )
                }
            } ?: emptyList()
    }

    fun loadDocumentsWithContentByWorkspaceIdAfterTime(workspaceId: String, time: Long): List<Document> =
        attachTagIds(loadDocumentsWithContentByWorkspaceIdAfterTimeRaw(workspaceId, time))

    private fun loadDocumentsWithContentByWorkspaceIdAfterTimeRaw(workspaceId: String, time: Long): List<Document> {
        return documentQueries?.selectWithContentByWorkspaceIdAfterTime(time, workspaceId)
            ?.executeAsList()
            ?.groupBy { it.id }
            ?.mapNotNull { (documentId, content) ->
                content.firstOrNull()?.let { document ->
                    val innerContent = content.filter { innerContent ->
                        // Only include top-level steps (no parent_id)
                        !innerContent.id_.isNullOrEmpty() && innerContent.parent_id == null
                    }.associate { innerContent ->
                        // Load child steps if this step has nested content
                        val childSteps = if (innerContent.has_inner_steps == true) {
                            loadChildSteps(innerContent.id_!!)
                        } else {
                            emptyList()
                        }

                        val storyStep = StoryStep(
                            id = innerContent.id_!!,
                            localId = innerContent.local_id!!,
                            type = StoryTypes.storyTypeOf(innerContent.type!!),
                            parentId = innerContent.parent_id,
                            url = innerContent.url,
                            path = innerContent.path,
                            text = innerContent.text,
                            checked = innerContent.checked ?: false,
                            steps = childSteps,
                            decoration = Decoration(
                                backgroundColor = innerContent.background_color,
                            ),
                            tags = innerContent.tags
                                ?.split(",")
                                ?.filter { it.isNotEmpty() }
                                ?.mapNotNull(TagInfo.Companion::fromString)
                                ?.toSet()
                                ?: emptySet(),
                            spans = innerContent.spans
                                ?.split(",")
                                ?.filter { it.isNotEmpty() }
                                ?.map(SpanInfo::fromString)
                                ?.toSet()
                                ?: emptySet(),
                            lastUpdatedAt = innerContent.last_updated_at_,
                            depth = StoryStep.clampDepth(innerContent.depth),
                            documentLink = innerContent.link_to_document?.let { docId ->
                                val title = documentQueries.selectTitleByDocumentId(docId)
                                    .executeAsOneOrNull()
                                DocumentLink(docId, title)
                            }
                        )

                        innerContent.position!! to storyStep.copy(dbPosition = innerContent.position)
                    }

                    Document(
                        id = documentId,
                        title = document.title,
                        content = innerContent,
                        createdAt = Instant.fromEpochMilliseconds(document.created_at),
                        lastUpdatedAt = Instant.fromEpochMilliseconds(document.last_updated_at),
                        lastSyncedAt = Instant.fromEpochMilliseconds(document.last_synced),
                        workspaceId = document.workspace_id,
                        favorite = document.favorite,
                        parentId = document.parent_document_id,
                        icon = document.icon?.let {
                            MenuItem.Icon(it, document.icon_tint)
                        },
                        isLocked = document.is_locked
                    )
                }
            } ?: emptyList()
    }

    fun loadDocumentWithContentById(documentId: String, workspaceId: String): Document? =
        loadDocumentWithContentByIdRaw(documentId, workspaceId)
            ?.let { document -> attachTagIds(listOf(document)).first() }

    private fun loadDocumentWithContentByIdRaw(documentId: String, workspaceId: String): Document? =
        documentQueries?.selectWithContentById(documentId, workspaceId)
            ?.executeAsList()
            ?.groupBy { it.id }
            ?.mapNotNull { (docId, content) ->
                content.firstOrNull()?.let { document ->
                    val innerContent = content.filter { innerContent ->
                        // Only include top-level steps (no parent_id)
                        !innerContent.id_.isNullOrEmpty() && innerContent.parent_id == null
                    }.associate { innerContent ->
                        // Load child steps if this step has nested content
                        val childSteps = if (innerContent.has_inner_steps == true) {
                            loadChildSteps(innerContent.id_!!)
                        } else {
                            emptyList()
                        }

                        val storyStep = StoryStep(
                            id = innerContent.id_!!,
                            localId = innerContent.local_id!!,
                            type = StoryTypes.storyTypeOf(innerContent.type!!),
                            parentId = innerContent.parent_id,
                            url = innerContent.url,
                            path = innerContent.path,
                            text = innerContent.text,
                            checked = innerContent.checked ?: false,
                            steps = childSteps,
                            decoration = Decoration(
                                backgroundColor = innerContent.background_color,
                            ),
                            tags = innerContent.tags
                                ?.split(",")
                                ?.filter { it.isNotEmpty() }
                                ?.mapNotNull(TagInfo.Companion::fromString)
                                ?.toSet()
                                ?: emptySet(),
                            spans = innerContent.spans
                                ?.split(",")
                                ?.filter { it.isNotEmpty() }
                                ?.map(SpanInfo::fromString)
                                ?.toSet()
                                ?: emptySet(),
                            lastUpdatedAt = innerContent.last_updated_at_,
                            depth = StoryStep.clampDepth(innerContent.depth),
                            documentLink = innerContent.link_to_document?.let { linkDocId ->
                                val title = documentQueries.selectTitleByDocumentId(linkDocId)
                                    .executeAsOneOrNull()
                                DocumentLink(linkDocId, title)
                            }
                        )

                        innerContent.position!! to storyStep.copy(dbPosition = innerContent.position)
                    }

                    Document(
                        id = docId,
                        title = document.title,
                        content = innerContent,
                        createdAt = Instant.fromEpochMilliseconds(document.created_at),
                        lastUpdatedAt = Instant.fromEpochMilliseconds(document.last_updated_at),
                        lastSyncedAt = Instant.fromEpochMilliseconds(document.last_synced),
                        workspaceId = document.workspace_id,
                        favorite = document.favorite,
                        parentId = document.parent_document_id,
                        icon = document.icon?.let {
                            MenuItem.Icon(it, document.icon_tint)
                        },
                        isLocked = document.is_locked
                    )
                }
            }
            ?.firstOrNull()

    fun loadDocumentByParentId(parentId: String, workspaceId: String): List<Document> =
        attachTagIds(loadDocumentByParentIdRaw(parentId, workspaceId))

    private fun loadDocumentByParentIdRaw(parentId: String, workspaceId: String): List<Document> {
        return documentQueries?.selectWithContentByParentId(parentId, workspaceId)
            ?.executeAsList()
            ?.groupBy { it.id }
            ?.mapNotNull { (documentId, content) ->
                content.firstOrNull()?.let { document ->
                    val innerContent = content.filter { innerContent ->
                        // Only include top-level steps (no parent_id)
                        innerContent.id_?.isNotEmpty() == true && innerContent.parent_id == null
                    }.associate { innerContent ->
                        // Load child steps if this step has nested content
                        val childSteps = if (innerContent.has_inner_steps == true) {
                            loadChildSteps(innerContent.id_!!)
                        } else {
                            emptyList()
                        }

                        val storyStep = StoryStep(
                            id = innerContent.id_!!,
                            localId = innerContent.local_id!!,
                            type = StoryTypes.storyTypeOf(innerContent.type!!),
                            parentId = innerContent.parent_id,
                            url = innerContent.url,
                            path = innerContent.path,
                            text = innerContent.text,
                            checked = innerContent.checked ?: false,
                            steps = childSteps,
                            decoration = Decoration(
                                backgroundColor = innerContent.background_color,
                            ),
                            tags = innerContent.tags
                                ?.split(",")
                                ?.filter { it.isNotEmpty() }
                                ?.mapNotNull(TagInfo.Companion::fromString)
                                ?.toSet()
                                ?: emptySet(),
                            spans = innerContent.spans
                                ?.split(",")
                                ?.filter { it.isNotEmpty() }
                                ?.map(SpanInfo::fromString)
                                ?.toSet()
                                ?: emptySet(),
                            lastUpdatedAt = innerContent.last_updated_at_,
                            depth = StoryStep.clampDepth(innerContent.depth),
                            documentLink = innerContent.link_to_document?.let { docId ->
                                val title = documentQueries.selectTitleByDocumentId(docId)
                                    .executeAsOneOrNull()
                                DocumentLink(docId, title)
                            }
                        )

                        innerContent.position!! to storyStep.copy(dbPosition = innerContent.position)
                    }

                    Document(
                        id = documentId,
                        title = document.title,
                        content = innerContent,
                        createdAt = Instant.fromEpochMilliseconds(document.created_at),
                        lastUpdatedAt = Instant.fromEpochMilliseconds(document.last_updated_at),
                        lastSyncedAt = Instant.fromEpochMilliseconds(document.last_synced),
                        workspaceId = document.workspace_id,
                        favorite = document.favorite,
                        parentId = document.parent_document_id,
                        icon = document.icon?.let {
                            MenuItem.Icon(it, document.icon_tint)
                        },
                        isLocked = document.is_locked
                    )
                }
            } ?: emptyList()
    }

    fun loadDocumentWithContentByTitle(title: String, workspaceId: String): Document? =
        documentQueries?.selectWithContentByTitle(title, workspaceId)
            ?.executeAsList()
            ?.groupBy { it.id }
            ?.mapNotNull { (documentId, content) ->
                content.firstOrNull()?.let { document ->
                    val innerContent = content.filter { innerContent ->
                        // Only include top-level steps (no parent_id)
                        !innerContent.id_.isNullOrEmpty() && innerContent.parent_id == null
                    }.associate { innerContent ->
                        // Load child steps if this step has nested content
                        val childSteps = if (innerContent.has_inner_steps == true) {
                            loadChildSteps(innerContent.id_!!)
                        } else {
                            emptyList()
                        }

                        val storyStep = StoryStep(
                            id = innerContent.id_!!,
                            localId = innerContent.local_id!!,
                            type = StoryTypes.storyTypeOf(innerContent.type!!),
                            parentId = innerContent.parent_id,
                            url = innerContent.url,
                            path = innerContent.path,
                            text = innerContent.text,
                            checked = innerContent.checked,
                            steps = childSteps,
                            decoration = Decoration(
                                backgroundColor = innerContent.background_color?.toInt(),
                            ),
                            tags = innerContent.tags
                                ?.split(",")
                                ?.filter { it.isNotEmpty() }
                                ?.mapNotNull(TagInfo.Companion::fromString)
                                ?.toSet()
                                ?: emptySet(),
                            spans = innerContent.spans
                                ?.split(",")
                                ?.filter { it.isNotEmpty() }
                                ?.map(SpanInfo::fromString)
                                ?.toSet()
                                ?: emptySet(),
                            lastUpdatedAt = innerContent.last_updated_at_,
                            depth = StoryStep.clampDepth(innerContent.depth),
                            documentLink = innerContent.link_to_document?.let { docId ->
                                val docTitle = documentQueries.selectTitleByDocumentId(docId)
                                    .executeAsOneOrNull()

                                DocumentLink(docId, docTitle)
                            }
                        )

                        innerContent.position!! to storyStep
                    }

                    Document(
                        id = documentId,
                        title = document.title,
                        content = innerContent,
                        createdAt = Instant.fromEpochMilliseconds(document.created_at),
                        lastUpdatedAt = Instant.fromEpochMilliseconds(document.last_updated_at),
                        lastSyncedAt = Instant.fromEpochMilliseconds(document.last_synced),
                        workspaceId = document.workspace_id,
                        favorite = document.favorite,
                        parentId = document.parent_document_id,
                        icon = document.icon?.let {
                            MenuItem.Icon(
                                it,
                                document.icon_tint
                            )
                        },
                        isLocked = document.is_locked
                    )
                }
            }
            ?.firstOrNull()

    // Delete and other operations - with real implementation
    fun deleteDocumentById(documentId: String) {
        val now = Clock.System.now().toEpochMilliseconds()
        documentQueries?.delete(now, documentId)
        storyStepQueries?.deleteByDocumentId(documentId)
    }

    /** Deletes the documents of [ids] that aren't another workspace's than [workspaceId]. */
    fun deleteDocumentByIds(ids: Set<String>, workspaceId: String) {
        val queries = documentQueries ?: return

        queries.transaction {
            val own = ids - documentIdsOfOtherWorkspaces(ids, workspaceId)
            if (own.isNotEmpty()) {
                queries.deleteByIds(Clock.System.now().toEpochMilliseconds(), own, workspaceId)
                storyStepQueries?.deleteByDocumentIds(own)
            }
        }
    }

    fun loadDocumentIdsByParentId(parentId: String, workspaceId: String): List<String> =
        documentQueries?.selectIdsByParentId(parentId, workspaceId)
            ?.executeAsList()
            ?: emptyList()

    fun loadAllFoldersByWorkspaceId(workspaceId: String): List<Folder> {
        return foldersQueries?.selectByWorkspace(workspaceId)
            ?.executeAsList()
            ?.map { it.toModel(0) }
            ?: emptyList()
    }

    /**
     * The documents of a folder with only their first [stepsPerDocument] top-level steps (nested
     * steps of those come along). Meant for listings, like the web app's folder view, that show
     * a preview and load the full document only when it is opened.
     */
    fun loadDocumentsPreviewByParentId(
        parentId: String,
        workspaceId: String,
        stepsPerDocument: Int
    ): List<Document> {
        val documents = documentQueries?.selectByParentIdAndWorkspace(parentId, workspaceId)
            ?.executeAsList()
            ?: return emptyList()

        return attachTagIds(
            documents.map { entity ->
                val content = if (stepsPerDocument > 0) {
                    storyStepQueries?.selectTopLevelByDocumentIdLimited(entity.id, stepsPerDocument.toLong())
                        ?.executeAsList()
                        ?.associate { step -> step.position to step.toStoryStep() }
                        ?: emptyMap()
                } else {
                    emptyMap()
                }

                Document(
                    id = entity.id,
                    title = entity.title,
                    content = content,
                    createdAt = Instant.fromEpochMilliseconds(entity.created_at),
                    lastUpdatedAt = Instant.fromEpochMilliseconds(entity.last_updated_at),
                    lastSyncedAt = Instant.fromEpochMilliseconds(entity.last_synced),
                    workspaceId = entity.workspace_id,
                    favorite = entity.favorite,
                    parentId = entity.parent_document_id,
                    icon = entity.icon?.let { MenuItem.Icon(it, entity.icon_tint) },
                    isLocked = entity.is_locked
                )
            }
        )
    }

    fun loadFoldersByParentId(parentId: String, workspaceId: String): List<Folder> =
        foldersQueries?.selectChildrenFolderByWorkspace(parentId, workspaceId)
            ?.executeAsList()
            ?.map { it.toModel(0) }
            ?: emptyList()

    fun deleteDocumentsByUserId(userId: String) {
        documentQueries?.deleteByUserId(Clock.System.now().toEpochMilliseconds(), userId)
    }

    fun deleteDocumentsByFolderId(folderId: String, workspaceId: String) {
        documentQueries?.deleteByFolderId(Clock.System.now().toEpochMilliseconds(), folderId, workspaceId)
    }

    fun addUserFavorite(userId: String, documentId: String, workspaceId: String) {
        userFavoriteQueries?.insert(
            userId,
            documentId,
            workspaceId,
            Clock.System.now().toEpochMilliseconds().toInt()
        )
    }

    fun removeUserFavorite(userId: String, documentId: String) {
        userFavoriteQueries?.delete(userId, documentId)
    }

    fun isUserFavorite(userId: String, documentId: String): Boolean {
        return userFavoriteQueries?.isFavorite(userId, documentId)
            ?.executeAsOneOrNull() ?: false
    }

    fun getUserFavoriteDocumentIds(userId: String, workspaceId: String): List<String> {
        return userFavoriteQueries?.selectByUserAndWorkspace(userId, workspaceId)
            ?.executeAsList() ?: emptyList()
    }

    fun moveToFolder(documentId: String, parentId: String) {
        documentQueries?.moveToFolder(
            parentId,
            Clock.System.now().toEpochMilliseconds(),
            documentId
        )
    }

    /** Soft delete: leaves a tombstone so the folder cannot be recreated by a stale client. */
    fun deleteFolder(folderId: String, workspaceId: String) {
        val now = Clock.System.now().toEpochMilliseconds()
        foldersQueries?.deleteFolder(
            deleted_at = now,
            last_updated_at = now,
            id = folderId,
            workspace_id = workspaceId
        )
    }

    fun moveFolderToFolder(folderId: String, parentId: String) {
        foldersQueries?.moveToFolder(
            parentId,
            Clock.System.now().toEpochMilliseconds(),
            folderId
        )
    }

    /**
     * Inserts or updates a StoryStep with a specific timestamp.
     */
    fun upsertStoryStep(storyStep: StoryStep, position: String, documentId: String, lastUpdatedAt: Long) {
        storyStep.run {
            storyStepQueries?.insert(
                id = id,
                local_id = localId,
                type = type.number,
                parent_id = parentId,
                url = url,
                path = path,
                text = text,
                checked = checked ?: false,
                position = position,
                document_id = documentId,
                is_group = isGroup,
                has_inner_steps = steps.isNotEmpty(),
                background_color = decoration.backgroundColor,
                tags = tags.joinToString(separator = ",") { it.tag.label },
                spans = spans.joinToString(separator = ",") { it.toText() },
                link_to_document = documentLink?.id,
                last_updated_at = lastUpdatedAt,
                depth = StoryStep.clampDepth(depth)
            )
        }
    }

    /**
     * Gets story steps for a document that were updated after the given timestamp.
     */
    fun getStoryStepsAfterTime(documentId: String, afterTime: Long): List<Pair<String, StoryStep>> {
        return storyStepQueries?.selectByDocumentIdAfterTime(documentId, afterTime)
            ?.executeAsList()
            ?.map { entity ->
                val storyStep = StoryStep(
                    id = entity.id,
                    localId = entity.local_id,
                    type = StoryTypes.storyTypeOf(entity.type),
                    parentId = entity.parent_id,
                    url = entity.url,
                    path = entity.path,
                    text = entity.text,
                    checked = entity.checked,
                    decoration = Decoration(
                        backgroundColor = entity.background_color
                    ),
                    tags = entity.tags
                        .split(",")
                        .filter { it.isNotEmpty() }
                        .mapNotNull(TagInfo.Companion::fromString)
                        .toSet(),
                    spans = entity.spans
                        .split(",")
                        .filter { it.isNotEmpty() }
                        .map(SpanInfo::fromString)
                        .toSet(),
                    documentLink = entity.link_to_document?.let { docId ->
                        val title = documentQueries?.selectTitleByDocumentId(docId)
                            ?.executeAsOneOrNull()
                        DocumentLink(docId, title)
                    },
                    lastUpdatedAt = entity.last_updated_at,
                    depth = StoryStep.clampDepth(entity.depth)
                )
                entity.position to storyStep
            } ?: emptyList()
    }

    /**
     * Gets a single StoryStep by ID.
     */
    fun getStoryStepById(storyStepId: String): Pair<String, StoryStep>? {
        return storyStepQueries?.selectById(storyStepId)
            ?.executeAsOneOrNull()
            ?.let { entity ->
                val storyStep = StoryStep(
                    id = entity.id,
                    localId = entity.local_id,
                    type = StoryTypes.storyTypeOf(entity.type),
                    parentId = entity.parent_id,
                    url = entity.url,
                    path = entity.path,
                    text = entity.text,
                    checked = entity.checked,
                    decoration = Decoration(
                        backgroundColor = entity.background_color
                    ),
                    tags = entity.tags
                        .split(",")
                        .filter { it.isNotEmpty() }
                        .mapNotNull(TagInfo.Companion::fromString)
                        .toSet(),
                    spans = entity.spans
                        .split(",")
                        .filter { it.isNotEmpty() }
                        .map(SpanInfo::fromString)
                        .toSet(),
                    documentLink = entity.link_to_document?.let { docId ->
                        val title = documentQueries?.selectTitleByDocumentId(docId)
                            ?.executeAsOneOrNull()
                        DocumentLink(docId, title)
                    },
                    lastUpdatedAt = entity.last_updated_at,
                    depth = StoryStep.clampDepth(entity.depth)
                )
                entity.position to storyStep
            }
    }

    /**
     * The id of the document the StoryStep with [storyStepId] belongs to, or null when there is
     * no such step.
     */
    fun getStoryStepDocumentId(storyStepId: String): String? {
        return storyStepQueries?.selectDocumentIdById(storyStepId)?.executeAsOneOrNull()
    }

    /**
     * Deletes a StoryStep by ID.
     */
    fun deleteStoryStepById(storyStepId: String) {
        storyStepQueries?.deleteById(storyStepId)
    }

    /**
     * Deletes multiple StorySteps by their IDs.
     */
    fun deleteStoryStepsByIds(storyStepIds: List<String>) {
        storyStepQueries?.deleteByIds(storyStepIds)
    }

    /**
     * Gets a published document by ID with its content.
     * Returns null if the document doesn't exist or is not published.
     */
    fun loadPublishedDocumentWithContentById(documentId: String): Document? =
        documentQueries?.selectPublishedWithContentById(documentId)
            ?.executeAsList()
            ?.groupBy { it.id }
            ?.mapNotNull { (docId, content) ->
                content.firstOrNull()?.let { document ->
                    val innerContent = content.filter { innerContent ->
                        // Only include top-level steps (no parent_id)
                        !innerContent.id_.isNullOrEmpty() && innerContent.parent_id == null
                    }.associate { innerContent ->
                        // Load child steps if this step has nested content
                        val childSteps = if (innerContent.has_inner_steps == true) {
                            loadChildSteps(innerContent.id_!!)
                        } else {
                            emptyList()
                        }

                        val storyStep = StoryStep(
                            id = innerContent.id_!!,
                            localId = innerContent.local_id!!,
                            type = StoryTypes.storyTypeOf(innerContent.type!!),
                            parentId = innerContent.parent_id,
                            url = innerContent.url,
                            path = innerContent.path,
                            text = innerContent.text,
                            checked = innerContent.checked ?: false,
                            steps = childSteps,
                            decoration = Decoration(
                                backgroundColor = innerContent.background_color,
                            ),
                            tags = innerContent.tags
                                ?.split(",")
                                ?.filter { it.isNotEmpty() }
                                ?.mapNotNull(TagInfo.Companion::fromString)
                                ?.toSet()
                                ?: emptySet(),
                            spans = innerContent.spans
                                ?.split(",")
                                ?.filter { it.isNotEmpty() }
                                ?.map(SpanInfo::fromString)
                                ?.toSet()
                                ?: emptySet(),
                            lastUpdatedAt = innerContent.last_updated_at_,
                            depth = StoryStep.clampDepth(innerContent.depth),
                            documentLink = innerContent.link_to_document?.let { linkDocId ->
                                val title = documentQueries.selectTitleByDocumentId(linkDocId)
                                    .executeAsOneOrNull()
                                DocumentLink(linkDocId, title)
                            }
                        )

                        innerContent.position!! to storyStep.copy(dbPosition = innerContent.position)
                    }

                    Document(
                        id = docId,
                        title = document.title,
                        content = innerContent,
                        createdAt = Instant.fromEpochMilliseconds(document.created_at),
                        lastUpdatedAt = Instant.fromEpochMilliseconds(document.last_updated_at),
                        lastSyncedAt = Instant.fromEpochMilliseconds(document.last_synced),
                        workspaceId = document.workspace_id,
                        favorite = document.favorite,
                        parentId = document.parent_document_id,
                        icon = document.icon?.let {
                            MenuItem.Icon(it, document.icon_tint)
                        },
                        isLocked = document.is_locked,
                        published = document.published
                    )
                }
            }
            ?.firstOrNull()

    /**
     * Sets the published status of a document.
     */
    fun setDocumentPublished(documentId: String, published: Boolean) {
        documentQueries?.setPublished(published, Clock.System.now().toEpochMilliseconds(), documentId)
    }

    /**
     * Updates only the document title without affecting story steps.
     */
    fun updateDocumentTitle(documentId: String, title: String) {
        val now = Clock.System.now().toEpochMilliseconds()
        documentQueries?.updateTitle(title, now, now, documentId)
    }

    /**
     * Marks the document as changed at [lastUpdatedAt] (client time, compared by the clients)
     * and synced at [lastSynced] (server time, the watermark of the folder diffs).
     */
    fun touchDocument(documentId: String, lastUpdatedAt: Long, lastSynced: Long) {
        documentQueries?.touch(lastUpdatedAt, lastSynced, documentId)
    }

    /**
     * Checks if a document is published.
     */
    fun isDocumentPublished(documentId: String): Boolean {
        return documentQueries?.isPublished(documentId)?.executeAsOneOrNull() ?: false
    }

    /**
     * Loads all document IDs in a workspace (lightweight query for memory-efficient processing).
     */
    fun loadDocumentIdsByWorkspaceId(workspaceId: String): List<String> =
        documentQueries?.selectIdsByWorkspaceId(workspaceId)
            ?.executeAsList()
            ?: emptyList()
}

fun Folder_entity.toModel(count: Long) =
    Folder(
        id = this.id,
        parentId = this.parent_id,
        title = title,
        createdAt = Instant.fromEpochMilliseconds(created_at.toLong()),
        lastUpdatedAt = Instant.fromEpochMilliseconds(last_updated_at ?: 0),
        workspaceId = workspace_id,
        itemCount = count,
        favorite = favorite,
        icon = if (this.icon != null && this.icon_tint != null) MenuItem.Icon(
            this.icon!!,
            this.icon_tint!!
        ) else null,
        lastSyncedAt = if (last_synced_at != null) {
            Instant.fromEpochMilliseconds(last_synced_at!!)
        } else {
            null
        },
        deleted = deleted
    )
