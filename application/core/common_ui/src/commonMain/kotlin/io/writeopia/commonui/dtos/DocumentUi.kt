package io.writeopia.commonui.dtos

import io.writeopia.common.utils.presentations.LocalPresentationStatus
import io.writeopia.common.utils.Node
import io.writeopia.sdk.models.document.Folder
import io.writeopia.sdk.models.document.MenuItem
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.utils.Traversable

sealed interface MenuItemUi : Node, Traversable {
    val documentId: String
    val title: String
    val selected: Boolean
    val isFavorite: Boolean
    val highlighted: Boolean
    val icon: MenuItem.Icon?

    data class DocumentUi(
        override val documentId: String,
        override val title: String,
        override val selected: Boolean,
        override val isFavorite: Boolean,
        val lastEdit: String,
        override val parentId: String,
        val preview: List<StoryStep>,
        override var depth: Int = 0,
        override val highlighted: Boolean,
        override val icon: MenuItem.Icon? = null,
        val isSynced: Boolean,
        /** Epoch milliseconds; 0 when it is not known. */
        val lastUpdatedAt: Long = 0,
    ) : MenuItemUi {

        override val id: String = documentId

        override fun addNotes(nodes: List<Node>) {
            throw IllegalStateException(
                "A DocumentUi should not contain other documents. Use FolderUI"
            )
        }

        override fun getNodes(): List<Node> = emptyList()
    }

    /**
     * A presentation Claude Code published: selected, favorited and moved like a document, opened
     * in the browser instead of the editor. [url] is its public link, empty while it is private.
     */
    data class PresentationUi(
        override val documentId: String,
        override val title: String,
        override val selected: Boolean,
        override val isFavorite: Boolean,
        override val parentId: String,
        val url: String,
        val workspaceId: String,
        override var depth: Int = 0,
        override val highlighted: Boolean = false,
        override val icon: MenuItem.Icon? = null,
        /** Epoch milliseconds; 0 when it is not known. */
        val lastUpdatedAt: Long = 0,
        /** Set when it lives only on this computer (made by a local model). */
        val localStatus: LocalPresentationStatus? = null,
    ) : MenuItemUi {

        override val id: String = documentId

        val isLocal: Boolean get() = localStatus != null

        val isPublished: Boolean get() = url.isNotBlank()

        override fun addNotes(nodes: List<Node>) {
            throw IllegalStateException("A PresentationUi doesn't contain other items. Use FolderUi")
        }

        override fun getNodes(): List<Node> = emptyList()
    }

    data class FolderUi(
        override val documentId: String,
        override val title: String,
        override val selected: Boolean = false,
        override val isFavorite: Boolean = false,
        val itemsCount: Long = 0,
        val lastUpdatedAt: Long = 0,
        override val parentId: String = "root",
        val expanded: Boolean = false,
        override var depth: Int = 0,
        val insideContent: MutableList<MenuItemUi> = mutableListOf(),
        override val highlighted: Boolean = false,
        override val icon: MenuItem.Icon? = null
    ) : MenuItemUi, Traversable {

        override val id: String = documentId

        override fun addNotes(nodes: List<Node>) {
            insideContent.addAll(nodes as List<MenuItemUi>)
        }

        override fun getNodes(): List<Node> = insideContent

        companion object {
            fun root() = FolderUi(
                documentId = Folder.ROOT_PATH,
                title = "",
                selected = false,
                isFavorite = false,
                itemsCount = 0,
                parentId = "",
                expanded = false,
                depth = 0,
                highlighted = false
            )
        }
    }
}
