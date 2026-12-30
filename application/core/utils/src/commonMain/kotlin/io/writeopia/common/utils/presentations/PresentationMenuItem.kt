@file:OptIn(ExperimentalTime::class)

package io.writeopia.common.utils.presentations

import io.writeopia.sdk.models.document.MenuItem
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * A presentation (published, or made on this computer), among the documents and folders of the menu: it sorts,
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
    /** Set when it was made on this computer by the local AI: only this computer has it. */
    val local: LocalPresentationState? = null,
) : MenuItem {
    override val icon: MenuItem.Icon? = null
}

/** How far a presentation made on this computer is. */
enum class LocalPresentationState(
    /** It has its slides, written or not: a browser can show it. */
    val canBeOpened: Boolean,
    /** The local AI is working on it. */
    val isWorking: Boolean,
) {
    PLANNING(canBeOpened = false, isWorking = true),
    WRITING(canBeOpened = true, isWorking = true),

    /** Stopped before it had any slide. */
    STOPPED(canBeOpened = false, isWorking = false),

    /** Stopped with slides still to write. */
    UNFINISHED(canBeOpened = true, isWorking = false),
    READY(canBeOpened = true, isWorking = false),
}
