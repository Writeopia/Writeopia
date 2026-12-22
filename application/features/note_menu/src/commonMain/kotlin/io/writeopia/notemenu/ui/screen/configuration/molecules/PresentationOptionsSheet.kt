package io.writeopia.notemenu.ui.screen.configuration.molecules

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Bottom sheet with the actions on one presentation: editing it, opening it, publishing it (or
 * copying its link and unpublishing it) and deleting it. It's what the "…" of a presentation card opens on touch screens, where
 * the desktop shows a dropdown menu.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PresentationOptionsSheet(
    title: String,
    onDismissRequest: () -> Unit,
    onEdit: () -> Unit,
    onOpen: () -> Unit,
    isPublished: Boolean,
    onCopyLink: () -> Unit,
    onPublish: () -> Unit,
    onUnpublish: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    sheetMaxWidth: Dp = 500.dp,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()

    // The sheet slides away before the action, which may open a screen or a dialog.
    val hideThen = { action: () -> Unit ->
        {
            coroutineScope.launch { sheetState.hide() }.invokeOnCompletion { action() }
            Unit
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        sheetMaxWidth = sheetMaxWidth,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.navigationBarsPadding().padding(horizontal = 16.dp)) {
            PresentationSection(
                title = title.ifBlank { "Untitled presentation" },
                onEdit = hideThen(onEdit),
                onOpen = hideThen(onOpen),
                isPublished = isPublished,
                onCopyLink = hideThen(onCopyLink),
                onPublish = hideThen(onPublish),
                onUnpublish = hideThen(onUnpublish),
                onDelete = hideThen(onDelete),
            )

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}
