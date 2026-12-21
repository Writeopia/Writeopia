package io.writeopia.notemenu.ui.screen.menu

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.notemenu.ui.screen.documents.ADD_NOTE_TEST_TAG
import io.writeopia.notemenu.ui.screen.presentation.PresentationEditBackHandler
import io.writeopia.resources.WrStrings

/** What the add menu of the phone shares between its button and its card. */
@Stable
internal class AddMenuState {
    var expanded by mutableStateOf(false)

    /** The bottom of the button in the window, where the card's bottom goes. */
    internal var buttonBottom by mutableFloatStateOf(Float.NaN)

    fun open() {
        expanded = true
    }

    fun close() {
        expanded = false
    }
}

@Composable
internal fun rememberAddMenuState() = remember { AddMenuState() }

private const val ADD_MENU_KEY = "addMenu"
private val CARD_SHAPE = RoundedCornerShape(28.dp)

/**
 * The "+" of the phone. A tap grows it into [AddMenuCard], the width of the screen, where it was
 * (Slack-like): the two share their bounds, so the button stretches into the card and back.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun SharedTransitionScope.AddMenuButton(
    state: AddMenuState,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = !state.expanded,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        FloatingActionButton(
            modifier = Modifier
                .sharedBounds(
                    rememberSharedContentState(ADD_MENU_KEY),
                    animatedVisibilityScope = this,
                    resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
                    clipInOverlayDuringTransition = OverlayClip(CARD_SHAPE),
                )
                .onGloballyPositioned { coordinates ->
                    state.buttonBottom = coordinates.positionInRoot().y + coordinates.size.height
                }
                .semantics { testTag = ADD_NOTE_TEST_TAG },
            containerColor = MaterialTheme.colorScheme.primary,
            onClick = state::open,
        ) {
            Icon(imageVector = WrIcons.add, contentDescription = WrStrings.add())
        }
    }
}

/**
 * The card the "+" grows into: as wide as the screen (with a margin), its bottom where the
 * button's was, over a dimmed screen. Back, a tap outside or a choice brings the button back.
 * [newPresentation] null hides Presentation (the private space).
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun SharedTransitionScope.AddMenuCard(
    state: AddMenuState,
    newDocument: () -> Unit,
    newFolder: () -> Unit,
    newPresentation: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    PresentationEditBackHandler(enabled = state.expanded, onBack = state::close)

    val choose = { action: () -> Unit ->
        state.close()
        action()
    }
    var hostBottom by remember { mutableFloatStateOf(Float.NaN) }
    val density = LocalDensity.current
    // From the bottom of this layer up to the bottom of the button.
    val bottomGap = if (hostBottom.isNaN() || state.buttonBottom.isNaN()) {
        16.dp
    } else {
        with(density) { (hostBottom - state.buttonBottom).coerceAtLeast(0f).toDp() }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coordinates ->
                hostBottom = coordinates.positionInRoot().y + coordinates.size.height
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(visible = state.expanded, enter = fadeIn(), exit = fadeOut()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.32f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = state::close,
                    )
                    .testTag("AddMenu.scrim")
            )
        }

        AnimatedVisibility(
            visible = state.expanded,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = bottomGap),
        ) {
            Surface(
                shape = CARD_SHAPE,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .sharedBounds(
                        rememberSharedContentState(ADD_MENU_KEY),
                        animatedVisibilityScope = this,
                        resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
                        clipInOverlayDuringTransition = OverlayClip(CARD_SHAPE),
                    )
                    .fillMaxWidth()
                    .testTag("AddMenu.card"),
            ) {
                Column(modifier = Modifier.padding(vertical = 12.dp)) {
                    Text(
                        text = WrStrings.add(),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                    AddMenuRow(WrStrings.document(), WrIcons.file, "AddMenu.document") { choose(newDocument) }
                    AddMenuRow(WrStrings.folder(), WrIcons.folder, "AddMenu.folder") { choose(newFolder) }
                    if (newPresentation != null) {
                        AddMenuRow(WrStrings.paAddPresentation(), WrIcons.presentation, "AddMenu.presentation") {
                            choose(newPresentation)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddMenuRow(text: String, icon: ImageVector, tag: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(text = text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}
