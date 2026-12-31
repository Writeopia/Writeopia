@file:OptIn(ExperimentalTime::class)

package io.writeopia.commonui.extensions

import io.writeopia.commonui.dtos.MenuItemUi
import io.writeopia.sdk.models.document.Folder
import io.writeopia.sdk.models.document.Document
import io.writeopia.sdk.models.document.MenuItem
import io.writeopia.common.utils.presentations.PresentationMenuItem
import io.writeopia.sdk.preview.PreviewParser
import kotlin.time.ExperimentalTime

fun Folder.toFolderUi(
    selected: Boolean = false,
    expanded: Boolean = false,
    highlighted: Boolean = false
): MenuItemUi.FolderUi =
    MenuItemUi.FolderUi(
        documentId = id,
        title = title,
        selected = selected,
        isFavorite = favorite,
        itemsCount = itemCount,
        lastUpdatedAt = lastUpdatedAt.toEpochMilliseconds(),
        expanded = expanded,
        parentId = parentId,
        highlighted = highlighted,
        icon = icon
    )

fun MenuItem.toUiCard(
    previewParser: PreviewParser? = null,
    selected: Boolean = false,
    limit: Int = 0,
    expanded: Boolean = false,
    highlighted: Boolean = false
): MenuItemUi =
    when (this) {
        is Folder -> this.toFolderUi(selected, expanded, highlighted)

        is Document -> MenuItemUi.DocumentUi(
            documentId = id,
            title = title,
            lastEdit = "",
            preview = content.values.let { previewParser?.preview(it, limit) ?: emptyList() },
            selected = selected,
            parentId = parentId,
            isFavorite = favorite,
            highlighted = highlighted,
            icon = icon,
            isSynced = lastSyncedAt?.let { synced -> lastUpdatedAt <= synced } ?: false,
            lastUpdatedAt = lastUpdatedAt.toEpochMilliseconds(),
        )

        is PresentationMenuItem -> MenuItemUi.PresentationUi(
            documentId = id,
            title = title,
            selected = selected,
            isFavorite = favorite,
            parentId = parentId,
            url = url,
            workspaceId = workspaceId,
            highlighted = highlighted,
            lastUpdatedAt = lastUpdatedAt.toEpochMilliseconds(),
            localStatus = localStatus,
        )

        else -> throw IllegalArgumentException("MenuItemUi could not me created")
    }
