@file:OptIn(ExperimentalTime::class)

package io.writeopia.common.utils.presentations

import io.writeopia.sdk.models.document.MenuItem
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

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
) : MenuItem {
    override val icon: MenuItem.Icon? = null
}
