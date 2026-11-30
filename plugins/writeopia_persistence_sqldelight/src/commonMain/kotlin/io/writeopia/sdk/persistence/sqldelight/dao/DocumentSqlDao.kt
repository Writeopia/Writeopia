@file:OptIn(ExperimentalTime::class)

package io.writeopia.sdk.persistence.sqldelight.dao

import io.writeopia.sdk.utils.iterables.Rank
import app.cash.sqldelight.async.coroutines.awaitAsList
import app.cash.sqldelight.async.coroutines.awaitAsOneOrNull
import io.writeopia.sdk.models.comment.Comment
import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.models.document.MenuItem
import io.writeopia.sdk.models.link.DocumentLink
import io.writeopia.sdk.models.span.SpanInfo
import io.writeopia.sdk.models.story.Decoration
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.document.PendingFavorite
import io.writeopia.sdk.models.story.StoryStepTombstone
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.models.story.TagInfo
import io.writeopia.sdk.search.DocumentSearch
import io.writeopia.sdk.models.extensions.sortWithOrderBy
import io.writeopia.sdk.models.sorting.OrderBy
import io.writeopia.sdk.persistence.sqldelight.toLong
import io.writeopia.sdk.sql.CommentEntityQueries
import io.writeopia.sdk.sql.DocumentEntityQueries
import io.writeopia.sdk.sql.DocumentTagLinkEntityQueries
import io.writeopia.sdk.sql.StoryStepEntity
import io.writeopia.sdk.sql.StoryStepEntityQueries
import io.writeopia.sdk.sql.PendingFavoriteEntityQueries
import io.writeopia.sdk.sql.StoryStepTombstoneEntityQueries
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

class DocumentSqlDao(
    private val documentQueries: DocumentEntityQueries?,
    private val storyStepQueries: StoryStepEntityQueries?,
    private val commentQueries: CommentEntityQueries?,
    private val documentTagLinkQueries: DocumentTagLinkEntityQueries? = null,
    private val storyStepTombstoneQueries: StoryStepTombstoneEntityQueries? = null,
    private val pendingFavoriteQueries: PendingFavoriteEntityQueries? = null,
) : DocumentSearch {

    @Deprecated("Pass CommentEntityQueries to preserve comment loading.")
    constructor(
        documentQueries: DocumentEntityQueries?,
        storyStepQueries: StoryStepEntityQueries?,
    ) : this(documentQueries, storyStepQueries, null, null)

    override suspend fun search(
        query: String,
        workspaceId: String,
    ): List<Document> =
        documentQueries?.query(query, workspace_id = workspaceId)
            ?.awaitAsList()
            ?.map { entity ->
                Document(
                    id = entity.id,
                    title = entity.title,
                    createdAt = Instant.fromEpochMilliseconds(entity.created_at),
                    lastUpdatedAt = Instant.fromEpochMilliseconds(entity.last_updated_at),
                    lastSyncedAt = entity.last_synced_at?.let(Instant::fromEpochMilliseconds),
                    workspaceId = entity.workspace_id,
                    favorite = entity.favorite == 1L,
                    parentId = entity.parent_document_id,
                    icon = entity.icon?.let { MenuItem.Icon(it, entity.icon_tint?.toInt()) },
                    isLocked = entity.is_locked == 1L
                )
            } ?: emptyList()

    override suspend fun getLastUpdatedAt(workspaceId: String): List<Document> =
        documentQueries?.selectLastUpdatedAtFromUser(workspaceId)
            ?.awaitAsList()
            ?.map { entity ->
                Document(
                    id = entity.id,
                    title = entity.title,
                    createdAt = Instant.fromEpochMilliseconds(entity.created_at),
                    lastUpdatedAt = Instant.fromEpochMilliseconds(entity.last_updated_at),
                    lastSyncedAt = entity.last_synced_at?.let(Instant::fromEpochMilliseconds),
                    workspaceId = entity.workspace_id,
                    favorite = entity.favorite == 1L,
                    parentId = entity.parent_document_id,
                    icon = entity.icon?.let { MenuItem.Icon(it, entity.icon_tint?.toInt()) },
                    isLocked = entity.is_locked == 1L
                )
            } ?: emptyList()

    suspend fun insertDocumentWithContent(document: Document) {
        val queries = documentQueries ?: return

        queries.transaction {
            val existing = queries.selectById(document.id).executeAsOneOrNull()
            require(existing == null || existing.workspace_id == document.workspaceId) {
                "Document does not belong to the requested workspace. existing: ${existing?.workspace_id}, document: ${document.workspaceId}"
            }

            storyStepQueries?.deleteByDocumentId(document.id)
            val tombstoned = tombstonedIdsAmong(document.content.values.flatMap { step -> step.allIds() })
            // Each step at its position: the key is the position, never the index in the map
            document.content.forEach { (position, storyStep) ->
                insertStoryStep(storyStep, position, document.id, tombstoned)
            }

            commentQueries?.deleteByDocumentId(document.id)
            document.commentConversations.forEach { (conversationId, comments) ->
                comments.forEachIndexed { commentPosition, comment ->
                    commentQueries?.insert(
                        comment.id,
                        conversationId,
                        document.id,
                        commentPosition.toLong(),
                        comment.text,
                        comment.deleted.toLong(),
                    )
                }
            }

            documentTagLinkQueries?.deleteByDocumentId(document.id)
            document.tagIds.forEach { tagId ->
                documentTagLinkQueries?.insert(document.id, tagId)
            }

            insertDocument(document)
        }
    }

    suspend fun insertDocument(document: Document) {
        documentQueries?.insert(
            id = document.id,
            title = document.title,
            created_at = document.createdAt.toEpochMilliseconds(),
            last_updated_at = document.lastUpdatedAt.toEpochMilliseconds(),
            last_synced_at = document.lastSyncedAt?.toEpochMilliseconds(),
            workspace_id = document.workspaceId,
            favorite = document.favorite.toLong(),
            parent_document_id = document.parentId,
            icon = document.icon?.label,
            icon_tint = document.icon?.tint?.toLong(),
            is_locked = document.isLocked.toLong(),
            deleted = document.deleted.toLong()
        )
    }

    /**
     * Saves a step and its nested steps. A step that was deleted here (it has a tombstone the
     * backend doesn't know of yet) is never written back, whatever is saving it.
     *
     * @param tombstoned The ids with a tombstone, when the caller already looked them up.
     */
    suspend fun insertStoryStep(
        storyStep: StoryStep,
        position: String,
        documentId: String,
        tombstoned: Set<String>? = null,
    ) {
        val tombstoned = tombstoned ?: tombstonedIdsAmong(storyStep.allIds())
        if (storyStep.id in tombstoned) return

        storyStep.run {
            storyStepQueries?.insert(
                id = id,
                local_id = localId,
                type = type.number.toLong(),
                parent_id = parentId,
                url = url,
                path = path,
                text = text,
                checked = checked.toLong(),
                position = position,
                document_id = documentId,
                is_group = isGroup.toLong(),
                has_inner_steps = steps.isNotEmpty().toLong(),
                background_color = decoration.backgroundColor?.toLong(),
                tags = tags.joinToString(separator = ",") { it.tag.label },
                spans = spans.joinToString(separator = ",") { it.toText() },
                link_to_document = documentLink?.id,
                last_updated_at = lastUpdatedAt,
                depth = StoryStep.clampDepth(depth).toLong()
            )

            // Recursively save nested steps with parent_id set to this step's id
            steps.forEachIndexed { index, childStep ->
                val childWithParent = childStep.copy(parentId = id)
                insertStoryStep(childWithParent, Rank.at(index), documentId, tombstoned)
            }
        }
    }

    suspend fun insertStorySteps(steps: List<Pair<String, StoryStep>>, documentId: String) {
        val tombstoned = tombstonedIdsAmong(steps.flatMap { (_, step) -> step.allIds() })
        steps.forEach { (position, storyStep) ->
            insertStoryStep(storyStep, position, documentId, tombstoned)
        }
    }

    private fun StoryStep.allIds(): List<String> = listOf(id) + steps.flatMap { child -> child.allIds() }

    private suspend fun tombstonedIdsAmong(ids: Collection<String>): Set<String> {
        val queries = storyStepTombstoneQueries ?: return emptySet()
        // In batches: SQLite binds one variable per id, and older builds allow 999.
        return ids.distinct().chunked(SQLITE_IDS_PER_QUERY)
            .flatMap { batch -> queries.selectStepIdsIn(batch).awaitAsList() }
            .toSet()
    }

    /**
     * Recursively loads child steps for a given parent step ID.
     */
    private suspend fun loadChildSteps(parentId: String): List<StoryStep> {
        return storyStepQueries?.selectByParentId(parentId)
            ?.awaitAsList()
            ?.map { entity ->
                val childSteps = if (entity.has_inner_steps == 1L) {
                    loadChildSteps(entity.id)
                } else {
                    emptyList()
                }

                StoryStep(
                    id = entity.id,
                    localId = entity.local_id,
                    type = StoryTypes.fromNumber(entity.type.toInt()).type,
                    parentId = entity.parent_id,
                    url = entity.url,
                    path = entity.path,
                    text = entity.text,
                    checked = entity.checked == 1L,
                    steps = childSteps,
                    decoration = Decoration(
                        backgroundColor = entity.background_color?.toInt(),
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
                            ?.awaitAsOneOrNull()
                        DocumentLink(docId, title)
                    },
                    dbPosition = entity.position,
                    lastUpdatedAt = entity.last_updated_at,
                    depth = StoryStep.clampDepth(entity.depth.toInt())
                )
            } ?: emptyList()
    }

    /**
     * Deletes a step the user removed. A tombstone is kept until the backend is told, so the
     * step is never recreated by a sync that still carries it.
     */
    suspend fun deleteStoryStep(storyStepId: String, documentId: String, deletedAt: Long) {
        val queries = storyStepQueries ?: return

        queries.transaction {
            val workspaceId = documentQueries?.selectById(documentId)?.awaitAsOneOrNull()?.workspace_id
            if (workspaceId != null) {
                storyStepTombstoneQueries?.insert(storyStepId, documentId, workspaceId, deletedAt)
            }
            queries.deleteById(storyStepId)
        }
    }

    @Deprecated("Use deleteStoryStep, which keeps a tombstone for the sync.")
    suspend fun deleteStoryStepById(storyStepId: String) {
        storyStepQueries?.deleteById(storyStepId)
    }

    suspend fun loadStoryStepTombstones(workspaceId: String): List<StoryStepTombstone> =
        storyStepTombstoneQueries?.selectByWorkspaceId(workspaceId)
            ?.awaitAsList()
            ?.map { entity ->
                StoryStepTombstone(
                    stepId = entity.step_id,
                    documentId = entity.document_id,
                    workspaceId = entity.workspace_id,
                    deletedAt = entity.deleted_at
                )
            }
            ?: emptyList()

    suspend fun deleteStoryStepTombstones(stepIds: Collection<String>) {
        stepIds.distinct().chunked(SQLITE_IDS_PER_QUERY).forEach { batch ->
            storyStepTombstoneQueries?.deleteByStepIds(batch)
        }
    }

    suspend fun loadPendingFavorites(workspaceId: String): List<PendingFavorite> =
        pendingFavoriteQueries?.selectByWorkspaceId(workspaceId)
            ?.awaitAsList()
            ?.map { entity ->
                PendingFavorite(
                    documentId = entity.document_id,
                    workspaceId = entity.workspace_id,
                    favorite = entity.favorite == 1L,
                    changedAt = entity.changed_at
                )
            }
            ?: emptyList()

    suspend fun savePendingFavorites(changes: Collection<PendingFavorite>) {
        val queries = pendingFavoriteQueries ?: return
        if (changes.isEmpty()) return
        queries.transaction {
            changes.forEach { change ->
                queries.insert(change.documentId, change.workspaceId, if (change.favorite) 1L else 0L, change.changedAt)
            }
        }
    }

    suspend fun deletePendingFavorite(change: PendingFavorite) {
        pendingFavoriteQueries?.deleteUpTo(change.documentId, change.changedAt)
    }

    /** Removes steps deleted on the backend. No tombstone: the backend has one already. */
    suspend fun deleteStoryStepsByIds(stepIds: Collection<String>, workspaceId: String) {
        stepIds.distinct().chunked(SQLITE_IDS_PER_QUERY).forEach { batch ->
            storyStepQueries?.deleteByIdsForWorkspace(batch, workspaceId)
        }
    }

    suspend fun loadDocumentById(id: String): Document? =
        documentQueries?.selectById(id)
            ?.awaitAsOneOrNull()
            ?.let { entity ->
                Document(
                    id = entity.id,
                    title = entity.title,
                    content = emptyMap(),
                    createdAt = Instant.fromEpochMilliseconds(entity.created_at),
                    lastUpdatedAt = Instant.fromEpochMilliseconds(entity.last_updated_at),
                    lastSyncedAt = entity.last_synced_at?.let(Instant::fromEpochMilliseconds),
                    workspaceId = entity.workspace_id,
                    favorite = entity.favorite == 1L,
                    parentId = entity.parent_document_id,
                    icon = entity.icon?.let {
                        MenuItem.Icon(
                            it,
                            entity.icon_tint?.toInt()
                        )
                    },
                    isLocked = entity.is_locked == 1L
                )
            }

    suspend fun loadDocumentWithContentByIds(
        id: List<String>,
        workspaceId: String,
    ): List<Document> =
        documentQueries?.selectWithContentByIds(id, workspaceId)
            ?.awaitAsList()
            ?.groupBy { it.id }
            ?.mapNotNull { (documentId, content) ->
                content.firstOrNull()?.let { document ->
                    val innerContent = content.filter { innerContent ->
                        // Only include top-level steps (no parent_id)
                        !innerContent.id_.isNullOrEmpty() && innerContent.parent_id == null
                    }.associate { innerContent ->
                        // Load child steps if this step has nested content
                        val childSteps = if (innerContent.has_inner_steps == 1L) {
                            loadChildSteps(innerContent.id_!!)
                        } else {
                            emptyList()
                        }

                        val storyStep = StoryStep(
                            id = innerContent.id_!!,
                            localId = innerContent.local_id!!,
                            type = StoryTypes.fromNumber(innerContent.type!!.toInt()).type,
                            parentId = innerContent.parent_id,
                            url = innerContent.url,
                            path = innerContent.path,
                            text = innerContent.text,
                            checked = innerContent.checked == 1L,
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
                            documentLink = innerContent.link_to_document?.let { documentId ->
                                val title = documentQueries.selectTitleByDocumentId(documentId)
                                    .awaitAsOneOrNull()

                                DocumentLink(documentId, title)
                            },
                            lastUpdatedAt = innerContent.last_updated_at_,
                            depth = StoryStep.clampDepth(innerContent.depth?.toInt())
                        )

                        innerContent.position!! to storyStep.copy(dbPosition = innerContent.position)
                    }

                    Document(
                        id = documentId,
                        title = document.title,
                        content = innerContent,
                        commentConversations = loadCommentConversations(documentId),
                        tagIds = loadTagIds(documentId),
                        createdAt = Instant.fromEpochMilliseconds(document.created_at),
                        lastUpdatedAt = Instant.fromEpochMilliseconds(document.last_updated_at),
                        lastSyncedAt = document.last_synced_at?.let(Instant::fromEpochMilliseconds),
                        workspaceId = document.workspace_id,
                        favorite = document.favorite == 1L,
                        parentId = document.parent_document_id,
                        icon = document.icon?.let {
                            MenuItem.Icon(
                                it,
                                document.icon_tint?.toInt()
                            )
                        },
                        isLocked = document.is_locked == 1L,
                        deleted = document.deleted == 1L
                    )
                }
            } ?: emptyList()

    suspend fun loadDocumentsWithContentByWorkspaceId(
        orderBy: String,
        workspaceId: String
    ): List<Document> {
        return documentQueries?.selectWithContentByUserId(workspaceId)
            ?.awaitAsList()
            ?.groupBy { it.id }
            ?.mapNotNull { (documentId, content) ->
                content.firstOrNull()?.let { document ->
                    val innerContent = content.filter { innerContent ->
                        // Only include top-level steps (no parent_id)
                        !innerContent.id_.isNullOrEmpty() && innerContent.parent_id == null
                    }.associate { innerContent ->
                        // Load child steps if this step has nested content
                        val childSteps = if (innerContent.has_inner_steps == 1L) {
                            loadChildSteps(innerContent.id_!!)
                        } else {
                            emptyList()
                        }

                        val storyStep = StoryStep(
                            id = innerContent.id_!!,
                            localId = innerContent.local_id!!,
                            type = StoryTypes.fromNumber(innerContent.type!!.toInt()).type,
                            parentId = innerContent.parent_id,
                            url = innerContent.url,
                            path = innerContent.path,
                            text = innerContent.text,
                            checked = innerContent.checked == 1L,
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
                            documentLink = innerContent.link_to_document?.let { documentId ->
                                val title = documentQueries.selectTitleByDocumentId(documentId)
                                    .awaitAsOneOrNull()

                                DocumentLink(documentId, title)
                            },
                            lastUpdatedAt = innerContent.last_updated_at_,
                            depth = StoryStep.clampDepth(innerContent.depth?.toInt())
                        )

                        innerContent.position!! to storyStep.copy(dbPosition = innerContent.position)
                    }

                    Document(
                        id = documentId,
                        title = document.title,
                        content = innerContent,
                        commentConversations = loadCommentConversations(documentId),
                        tagIds = loadTagIds(documentId),
                        createdAt = Instant.fromEpochMilliseconds(document.created_at),
                        lastUpdatedAt = Instant.fromEpochMilliseconds(document.last_updated_at),
                        lastSyncedAt = document.last_synced_at?.let(Instant::fromEpochMilliseconds),
                        workspaceId = document.workspace_id,
                        favorite = document.favorite == 1L,
                        parentId = document.parent_document_id,
                        icon = document.icon?.let {
                            MenuItem.Icon(
                                it,
                                document.icon_tint?.toInt()
                            )
                        },
                        isLocked = document.is_locked == 1L,
                        deleted = document.deleted == 1L
                    )
                }
            }
            ?.sortWithOrderBy(OrderBy.fromString(orderBy))
            ?: emptyList()
    }

    suspend fun loadFavDocumentsWithContentByUserId(
        orderBy: String,
        workspaceId: String
    ): List<Document> {
        return documentQueries?.selectFavoritesWithContentByUserId(workspaceId)
            ?.awaitAsList()
            ?.groupBy { it.id }
            ?.mapNotNull { (documentId, content) ->
                content.firstOrNull()?.let { document ->
                    val innerContent = content.filter { innerContent ->
                        // Only include top-level steps (no parent_id)
                        !innerContent.id_.isNullOrEmpty() && innerContent.parent_id == null
                    }.associate { innerContent ->
                        // Load child steps if this step has nested content
                        val childSteps = if (innerContent.has_inner_steps == 1L) {
                            loadChildSteps(innerContent.id_!!)
                        } else {
                            emptyList()
                        }

                        val storyStep = StoryStep(
                            id = innerContent.id_!!,
                            localId = innerContent.local_id!!,
                            type = StoryTypes.fromNumber(innerContent.type!!.toInt()).type,
                            parentId = innerContent.parent_id,
                            url = innerContent.url,
                            path = innerContent.path,
                            text = innerContent.text,
                            checked = innerContent.checked == 1L,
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
                            documentLink = innerContent.link_to_document?.let { documentId ->
                                val title = documentQueries.selectTitleByDocumentId(documentId)
                                    .awaitAsOneOrNull()

                                DocumentLink(documentId, title)
                            },
                            lastUpdatedAt = innerContent.last_updated_at_,
                            depth = StoryStep.clampDepth(innerContent.depth?.toInt())
                        )

                        innerContent.position!! to storyStep.copy(dbPosition = innerContent.position)
                    }

                    Document(
                        id = documentId,
                        title = document.title,
                        content = innerContent,
                        commentConversations = loadCommentConversations(documentId),
                        tagIds = loadTagIds(documentId),
                        createdAt = Instant.fromEpochMilliseconds(document.created_at),
                        lastUpdatedAt = Instant.fromEpochMilliseconds(document.last_updated_at),
                        lastSyncedAt = document.last_synced_at?.let(Instant::fromEpochMilliseconds),
                        workspaceId = document.workspace_id,
                        favorite = document.favorite == 1L,
                        parentId = document.parent_document_id,
                        icon = document.icon?.let {
                            MenuItem.Icon(
                                it,
                                document.icon_tint?.toInt()
                            )
                        },
                        isLocked = document.is_locked == 1L,
                        deleted = document.deleted == 1L
                    )
                }
            }
            ?.sortWithOrderBy(OrderBy.fromString(orderBy))
            ?: emptyList()
    }

    suspend fun loadDocumentsWithContentByUserIdAfterTime(
        workspaceId: String,
        time: Long
    ): List<Document> {
        return documentQueries?.selectWithContentByUserIdAfterTime(workspaceId, time)
            ?.awaitAsList()
            ?.groupBy { it.id }
            ?.mapNotNull { (documentId, content) ->
                content.firstOrNull()?.let { document ->
                    val innerContent = content.filter { innerContent ->
                        // Only include top-level steps (no parent_id)
                        !innerContent.id_.isNullOrEmpty() && innerContent.parent_id == null
                    }.associate { innerContent ->
                        // Load child steps if this step has nested content
                        val childSteps = if (innerContent.has_inner_steps == 1L) {
                            loadChildSteps(innerContent.id_!!)
                        } else {
                            emptyList()
                        }

                        val storyStep = StoryStep(
                            id = innerContent.id_!!,
                            localId = innerContent.local_id!!,
                            type = StoryTypes.fromNumber(innerContent.type!!.toInt()).type,
                            parentId = innerContent.parent_id,
                            url = innerContent.url,
                            path = innerContent.path,
                            text = innerContent.text,
                            checked = innerContent.checked == 1L,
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
                            documentLink = innerContent.link_to_document?.let { documentId ->
                                val title = documentQueries.selectTitleByDocumentId(documentId)
                                    .awaitAsOneOrNull()

                                DocumentLink(documentId, title)
                            },
                            lastUpdatedAt = innerContent.last_updated_at_,
                            depth = StoryStep.clampDepth(innerContent.depth?.toInt())
                        )

                        innerContent.position!! to storyStep.copy(dbPosition = innerContent.position)
                    }

                    Document(
                        id = documentId,
                        title = document.title,
                        content = innerContent,
                        commentConversations = loadCommentConversations(documentId),
                        tagIds = loadTagIds(documentId),
                        createdAt = Instant.fromEpochMilliseconds(document.created_at),
                        lastUpdatedAt = Instant.fromEpochMilliseconds(document.last_updated_at),
                        lastSyncedAt = document.last_synced_at?.let(Instant::fromEpochMilliseconds),
                        workspaceId = document.workspace_id,
                        favorite = document.favorite == 1L,
                        parentId = document.parent_document_id,
                        icon = document.icon?.let {
                            MenuItem.Icon(
                                it,
                                document.icon_tint?.toInt()
                            )
                        },
                        isLocked = document.is_locked == 1L,
                        deleted = document.deleted == 1L
                    )
                }
            } ?: emptyList()
    }

    suspend fun loadDocumentsWithContentByFolderIdAfterTime(
        workspaceId: String,
        time: Long
    ): List<Document> {
        return documentQueries?.selectWithContentByUserIdAfterTime(workspaceId, time)
            ?.awaitAsList()
            ?.groupBy { it.id }
            ?.mapNotNull { (documentId, content) ->
                content.firstOrNull()?.let { document ->
                    val innerContent = content.filter { innerContent ->
                        // Only include top-level steps (no parent_id)
                        !innerContent.id_.isNullOrEmpty() && innerContent.parent_id == null
                    }.associate { innerContent ->
                        // Load child steps if this step has nested content
                        val childSteps = if (innerContent.has_inner_steps == 1L) {
                            loadChildSteps(innerContent.id_!!)
                        } else {
                            emptyList()
                        }

                        val storyStep = StoryStep(
                            id = innerContent.id_!!,
                            localId = innerContent.local_id!!,
                            type = StoryTypes.fromNumber(innerContent.type!!.toInt()).type,
                            parentId = innerContent.parent_id,
                            url = innerContent.url,
                            path = innerContent.path,
                            text = innerContent.text,
                            checked = innerContent.checked == 1L,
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
                            documentLink = innerContent.link_to_document?.let { documentId ->
                                val title = documentQueries.selectTitleByDocumentId(documentId)
                                    .awaitAsOneOrNull()

                                DocumentLink(documentId, title)
                            },
                            lastUpdatedAt = innerContent.last_updated_at_,
                            depth = StoryStep.clampDepth(innerContent.depth?.toInt())
                        )

                        innerContent.position!! to storyStep.copy(dbPosition = innerContent.position)
                    }

                    Document(
                        id = documentId,
                        title = document.title,
                        content = innerContent,
                        commentConversations = loadCommentConversations(documentId),
                        tagIds = loadTagIds(documentId),
                        createdAt = Instant.fromEpochMilliseconds(document.created_at),
                        lastUpdatedAt = Instant.fromEpochMilliseconds(document.last_updated_at),
                        lastSyncedAt = document.last_synced_at?.let(Instant::fromEpochMilliseconds),
                        workspaceId = document.workspace_id,
                        favorite = document.favorite == 1L,
                        parentId = document.parent_document_id,
                        icon = document.icon?.let {
                            MenuItem.Icon(
                                it,
                                document.icon_tint?.toInt()
                            )
                        },
                        isLocked = document.is_locked == 1L,
                        deleted = document.deleted == 1L
                    )
                }
            } ?: emptyList()
    }

    suspend fun deleteDocumentById(documentId: String, workspaceId: String) {
        documentQueries?.delete(Clock.System.now().toEpochMilliseconds(), documentId, workspaceId)
        storyStepQueries?.deleteByDocumentId(documentId)
    }

    suspend fun deleteDocumentByIds(ids: Set<String>, workspaceId: String) {
        documentQueries?.deleteByIds(Clock.System.now().toEpochMilliseconds(), ids, workspaceId)
        storyStepQueries?.deleteByDocumentIds(ids)
    }

    /**
     * Hard delete: permanently removes documents from database.
     * Use this after backend has confirmed the deletion.
     * Both document and story step deletions are performed atomically in a transaction.
     */
    suspend fun hardDeleteDocumentByIds(ids: Set<String>, workspaceId: String) {
        val queries = documentQueries ?: return

        // Keep workspace ownership checks inside the transaction that removes child rows.
        queries.transaction {
            commentQueries?.deleteByDocumentIdsForWorkspace(ids, workspaceId)
            documentTagLinkQueries?.deleteByDocumentIdsForWorkspace(ids, workspaceId)
            storyStepQueries?.deleteByDocumentIdsForWorkspace(ids, workspaceId)
            queries.hardDeleteByIds(ids, workspaceId)
        }
    }

    /**
     * Get all soft-deleted documents for a workspace.
     * Use this to find documents that need to be synced to backend for deletion.
     */
    suspend fun getSoftDeletedDocuments(workspaceId: String): List<Document> =
        documentQueries?.selectSoftDeletedByWorkspace(workspaceId)
            ?.awaitAsList()
            ?.map { entity ->
                Document(
                    id = entity.id,
                    title = entity.title,
                    createdAt = Instant.fromEpochMilliseconds(entity.created_at),
                    lastUpdatedAt = Instant.fromEpochMilliseconds(entity.last_updated_at),
                    lastSyncedAt = entity.last_synced_at?.let(Instant::fromEpochMilliseconds),
                    workspaceId = entity.workspace_id,
                    favorite = entity.favorite == 1L,
                    parentId = entity.parent_document_id,
                    icon = entity.icon?.let { MenuItem.Icon(it, entity.icon_tint?.toInt()) },
                    isLocked = entity.is_locked == 1L,
                    deleted = true
                )
            } ?: emptyList()

    suspend fun loadDocumentWithContentById(documentId: String, workspaceId: String): Document? =
        documentQueries?.selectWithContentById(documentId, workspaceId)
            ?.awaitAsList()
            ?.groupBy { it.id }
            ?.mapNotNull { (documentId, content) ->
                content.firstOrNull()?.let { document ->
                    val innerContent = content.filter { innerContent ->
                        // Only include top-level steps (no parent_id)
                        !innerContent.id_.isNullOrEmpty() && innerContent.parent_id == null
                    }.associate { innerContent ->
                        // Load child steps if this step has nested content
                        val childSteps = if (innerContent.has_inner_steps == 1L) {
                            loadChildSteps(innerContent.id_!!)
                        } else {
                            emptyList()
                        }

                        val storyStep = StoryStep(
                            id = innerContent.id_!!,
                            localId = innerContent.local_id!!,
                            type = StoryTypes.fromNumber(innerContent.type!!.toInt()).type,
                            parentId = innerContent.parent_id,
                            url = innerContent.url,
                            path = innerContent.path,
                            text = innerContent.text,
                            checked = innerContent.checked == 1L,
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
                            documentLink = innerContent.link_to_document?.let { documentId ->
                                val title = documentQueries.selectTitleByDocumentId(documentId)
                                    .awaitAsOneOrNull()

                                DocumentLink(documentId, title)
                            },
                            lastUpdatedAt = innerContent.last_updated_at_,
                            depth = StoryStep.clampDepth(innerContent.depth?.toInt())
                        )

                        innerContent.position!! to storyStep.copy(dbPosition = innerContent.position)
                    }

                    Document(
                        id = documentId,
                        title = document.title,
                        content = innerContent,
                        commentConversations = loadCommentConversations(documentId),
                        tagIds = loadTagIds(documentId),
                        createdAt = Instant.fromEpochMilliseconds(document.created_at),
                        lastUpdatedAt = Instant.fromEpochMilliseconds(document.last_updated_at),
                        lastSyncedAt = document.last_synced_at?.let(Instant::fromEpochMilliseconds),
                        workspaceId = document.workspace_id,
                        favorite = document.favorite == 1L,
                        parentId = document.parent_document_id,
                        icon = document.icon?.let {
                            MenuItem.Icon(
                                it,
                                document.icon_tint?.toInt()
                            )
                        },
                        isLocked = document.is_locked == 1L,
                        deleted = document.deleted == 1L
                    )
                }
            }
            ?.firstOrNull()

    suspend fun loadDocumentByParentId(parentId: String, workspaceId: String): List<Document> {
        return documentQueries?.selectWithContentByParentId(parentId, workspaceId)
            ?.awaitAsList()
            ?.groupBy { it.id }
            ?.mapNotNull { (documentId, content) ->
                content.firstOrNull()?.let { document ->
                    val innerContent = content.filter { innerContent ->
                        // Only include top-level steps (no parent_id)
                        innerContent.id_?.isNotEmpty() == true && innerContent.parent_id == null
                    }.associate { innerContent ->
                        // Load child steps if this step has nested content
                        val childSteps = if (innerContent.has_inner_steps == 1L) {
                            loadChildSteps(innerContent.id_!!)
                        } else {
                            emptyList()
                        }

                        val storyStep = StoryStep(
                            id = innerContent.id_!!,
                            localId = innerContent.local_id!!,
                            type = StoryTypes.fromNumber(innerContent.type!!.toInt()).type,
                            parentId = innerContent.parent_id,
                            url = innerContent.url,
                            path = innerContent.path,
                            text = innerContent.text,
                            checked = innerContent.checked == 1L,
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
                            documentLink = innerContent.link_to_document?.let { documentId ->
                                val title = documentQueries.selectTitleByDocumentId(documentId)
                                    .awaitAsOneOrNull()

                                DocumentLink(documentId, title)
                            },
                            lastUpdatedAt = innerContent.last_updated_at_,
                            depth = StoryStep.clampDepth(innerContent.depth?.toInt())
                        )

                        innerContent.position!! to storyStep.copy(dbPosition = innerContent.position)
                    }

                    Document(
                        id = documentId,
                        title = document.title,
                        content = innerContent,
                        commentConversations = loadCommentConversations(documentId),
                        tagIds = loadTagIds(documentId),
                        createdAt = Instant.fromEpochMilliseconds(document.created_at),
                        lastUpdatedAt = Instant.fromEpochMilliseconds(document.last_updated_at),
                        lastSyncedAt = document.last_synced_at?.let(Instant::fromEpochMilliseconds),
                        workspaceId = document.workspace_id,
                        favorite = document.favorite == 1L,
                        parentId = document.parent_document_id,
                        icon = document.icon?.let {
                            MenuItem.Icon(
                                it,
                                document.icon_tint?.toInt()
                            )
                        },
                        isLocked = document.is_locked == 1L,
                        deleted = document.deleted == 1L
                    )
                }
            } ?: emptyList()
    }

    suspend fun loadOutdatedDocumentByParentId(
        parentId: String,
        workspaceId: String
    ): List<Document> {
        return documentQueries?.selectWithContentByFolderIdOutdatedDocuments(parentId, workspaceId)
            ?.awaitAsList()
            ?.groupBy { it.id }
            ?.mapNotNull { (documentId, content) ->
                content.firstOrNull()?.let { document ->
                    val innerContent = content.filter { innerContent ->
                        // Only include top-level steps (no parent_id)
                        innerContent.id_?.isNotEmpty() == true && innerContent.parent_id == null
                    }.associate { innerContent ->
                        // Load child steps if this step has nested content
                        val childSteps = if (innerContent.has_inner_steps == 1L) {
                            loadChildSteps(innerContent.id_!!)
                        } else {
                            emptyList()
                        }

                        val storyStep = StoryStep(
                            id = innerContent.id_!!,
                            localId = innerContent.local_id!!,
                            type = StoryTypes.fromNumber(innerContent.type!!.toInt()).type,
                            parentId = innerContent.parent_id,
                            url = innerContent.url,
                            path = innerContent.path,
                            text = innerContent.text,
                            checked = innerContent.checked == 1L,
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
                            documentLink = innerContent.link_to_document?.let { documentId ->
                                val title = documentQueries.selectTitleByDocumentId(documentId)
                                    .awaitAsOneOrNull()

                                DocumentLink(documentId, title)
                            },
                            lastUpdatedAt = innerContent.last_updated_at_,
                            depth = StoryStep.clampDepth(innerContent.depth?.toInt())
                        )

                        innerContent.position!! to storyStep.copy(dbPosition = innerContent.position)
                    }

                    Document(
                        id = documentId,
                        title = document.title,
                        content = innerContent,
                        commentConversations = loadCommentConversations(documentId),
                        tagIds = loadTagIds(documentId),
                        createdAt = Instant.fromEpochMilliseconds(document.created_at),
                        lastUpdatedAt = Instant.fromEpochMilliseconds(document.last_updated_at),
                        lastSyncedAt = document.last_synced_at?.let(Instant::fromEpochMilliseconds),
                        workspaceId = document.workspace_id,
                        favorite = document.favorite == 1L,
                        parentId = document.parent_document_id,
                        icon = document.icon?.let {
                            MenuItem.Icon(
                                it,
                                document.icon_tint?.toInt()
                            )
                        },
                        isLocked = document.is_locked == 1L,
                        deleted = document.deleted == 1L,
                    )
                }
            } ?: emptyList()
    }

    suspend fun loadOutdatedDocumentByWorkspaceId(workspaceId: String): List<Document> {
        return documentQueries?.selectWithContentByWorkspaceIdOutdatedDocuments(workspaceId)
            ?.awaitAsList()
            ?.groupBy { it.id }
            ?.mapNotNull { (documentId, content) ->
                content.firstOrNull()?.let { document ->
                    val innerContent = content.filter { innerContent ->
                        // Only include top-level steps (no parent_id)
                        innerContent.id_?.isNotEmpty() == true && innerContent.parent_id == null
                    }.associate { innerContent ->
                        // Load child steps if this step has nested content
                        val childSteps = if (innerContent.has_inner_steps == 1L) {
                            loadChildSteps(innerContent.id_!!)
                        } else {
                            emptyList()
                        }

                        val storyStep = StoryStep(
                            id = innerContent.id_!!,
                            localId = innerContent.local_id!!,
                            type = StoryTypes.fromNumber(innerContent.type!!.toInt()).type,
                            parentId = innerContent.parent_id,
                            url = innerContent.url,
                            path = innerContent.path,
                            text = innerContent.text,
                            checked = innerContent.checked == 1L,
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
                            documentLink = innerContent.link_to_document?.let { documentId ->
                                val title = documentQueries.selectTitleByDocumentId(documentId)
                                    .awaitAsOneOrNull()

                                DocumentLink(documentId, title)
                            },
                            lastUpdatedAt = innerContent.last_updated_at_,
                            depth = StoryStep.clampDepth(innerContent.depth?.toInt())
                        )

                        innerContent.position!! to storyStep.copy(dbPosition = innerContent.position)
                    }

                    Document(
                        id = documentId,
                        title = document.title,
                        content = innerContent,
                        commentConversations = loadCommentConversations(documentId),
                        tagIds = loadTagIds(documentId),
                        createdAt = Instant.fromEpochMilliseconds(document.created_at),
                        lastUpdatedAt = Instant.fromEpochMilliseconds(document.last_updated_at),
                        lastSyncedAt = document.last_synced_at?.let(Instant::fromEpochMilliseconds),
                        workspaceId = document.workspace_id,
                        favorite = document.favorite == 1L,
                        parentId = document.parent_document_id,
                        icon = document.icon?.let {
                            MenuItem.Icon(
                                it,
                                document.icon_tint?.toInt()
                            )
                        },
                        isLocked = document.is_locked == 1L,
                        deleted = document.deleted == 1L,
                    )
                }
            } ?: emptyList()
    }

    suspend fun loadDocumentIdsByParentId(parentId: String): List<String> =
        documentQueries?.selectIdsByParentId(parentId)
            ?.awaitAsList()
            ?: emptyList()

    suspend fun deleteDocumentsByUserId(workspaceId: String) {
        documentQueries?.deleteByUserId(Clock.System.now().toEpochMilliseconds(), workspaceId)
    }

    suspend fun deleteDocumentsByFolderId(folderId: String, workspaceId: String) {
        documentQueries?.deleteByFolderId(Clock.System.now().toEpochMilliseconds(), folderId, workspaceId)
    }

    suspend fun favoriteById(documentId: String) {
        documentQueries?.favoriteById(documentId)
    }

    suspend fun unFavoriteById(documentId: String) {
        documentQueries?.unFavoriteById(documentId)
    }

    suspend fun moveToFolder(documentId: String, parentId: String) {
        documentQueries?.moveToFolder(
            parentId,
            Clock.System.now().toEpochMilliseconds(),
            documentId
        )
    }

    suspend fun updateStoryStepUrl(url: String, id: String) {
        storyStepQueries?.updateUrl(url, id)
    }

    private suspend fun loadCommentConversations(
        documentId: String,
    ): Map<String, List<Comment>> =
        commentQueries
            ?.selectByDocumentId(documentId)
            ?.awaitAsList()
            ?.groupBy { entity -> entity.conversation_id }
            ?.mapValues { (_, entities) ->
                entities.map { entity ->
                    Comment(
                        id = entity.id,
                        text = entity.text,
                        deleted = entity.deleted == 1L,
                    )
                }
            }
            ?: emptyMap()

    private suspend fun loadTagIds(documentId: String): Set<String> =
        documentTagLinkQueries
            ?.selectByDocumentId(documentId)
            ?.awaitAsList()
            ?.toSet()
            ?: emptySet()

    suspend fun queryUnsyncedImagesSteps(): List<StoryStep> {
        return storyStepQueries?.selectUnSyncedSteps()
            ?.awaitAsList()
            ?.map { innerContent ->
                // Load child steps if this step has nested content
                val childSteps = if (innerContent.has_inner_steps == 1L) {
                    loadChildSteps(innerContent.id)
                } else {
                    emptyList()
                }

                val storyStep = StoryStep(
                    id = innerContent.id,
                    localId = innerContent.local_id,
                    type = StoryTypes.fromNumber(innerContent.type.toInt()).type,
                    parentId = innerContent.parent_id,
                    url = innerContent.url,
                    path = innerContent.path,
                    text = innerContent.text,
                    checked = innerContent.checked == 1L,
                    steps = childSteps,
                    decoration = Decoration(
                        backgroundColor = innerContent.background_color?.toInt(),
                    ),
                    tags = innerContent.tags
                        .split(",")
                        .filter { it.isNotEmpty() }
                        .mapNotNull(TagInfo.Companion::fromString)
                        .toSet(),
                    spans = innerContent.spans
                        .split(",")
                        .filter { it.isNotEmpty() }
                        .map(SpanInfo::fromString)
                        .toSet(),
                    documentLink = innerContent.link_to_document?.let { documentId ->
                        val title = documentQueries?.selectTitleByDocumentId(documentId)
                            ?.awaitAsOneOrNull()

                        DocumentLink(documentId, title)
                    },
                    lastUpdatedAt = innerContent.last_updated_at,
                    depth = StoryStep.clampDepth(innerContent.depth.toInt())
                )

                storyStep
            }
            ?: emptyList()
    }

    private companion object {
        /** Ids per `IN (...)` query: SQLite binds one variable per id, and builds before 3.32 allow 999. */
        const val SQLITE_IDS_PER_QUERY = 500
    }
}
