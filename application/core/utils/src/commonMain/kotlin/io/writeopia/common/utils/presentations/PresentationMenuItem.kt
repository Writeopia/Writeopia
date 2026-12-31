@file:OptIn(ExperimentalTime::class)

package io.writeopia.common.utils.presentations

import io.writeopia.sdk.models.document.MenuItem
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** How far a presentation made on this computer, by a local model, is. */
enum class LocalPresentationStatus {
    /** The model is writing it. */
    WRITING,

    /** Some of it isn't written, and nobody is writing it. */
    UNFINISHED,

    READY,
}

/**
 * A presentation Claude Code published, among the documents and folders of the menu: it sorts,
 * moves, gets favorited and selected like them. [parentId] is its folder; [url] is its public
 * link, empty while it is private.
 */
data class PresentationMenuItem(
    override val id: String,
    override val title: String,
    override val createdAt: Instant,
    override val lastUpdatedAt: Instant,
    override val workspaceId: String,
    override val favorite: Boolean,
    override val parentId: String,
    val url: String,
    /** The document the presentation was made from. */
    val documentId: String,
    /** Set when it was made by a local model and lives only on this computer, with no link to share. */
    val localStatus: LocalPresentationStatus? = null,
) : MenuItem {
    override val icon: MenuItem.Icon? = null
}
