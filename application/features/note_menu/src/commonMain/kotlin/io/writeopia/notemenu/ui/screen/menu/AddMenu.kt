package io.writeopia.notemenu.ui.screen.menu

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.commonui.DimBars
import io.writeopia.commonui.SCREEN_DIM_COLOR
import io.writeopia.notemenu.ui.screen.documents.ADD_NOTE_TEST_TAG
import io.writeopia.notemenu.ui.screen.presentation.PresentationEditBackHandler
import io.writeopia.notemenu.utils.addMenuIconsInAccent
import io.writeopia.resources.WrStrings
import io.writeopia.theme.WriteopiaTheme

/**
 * Where the card goes on a wide screen (the desktop): [width] wide instead of the width of the
 * screen, its bottom end corner where the one of the button is, [end] and [bottom] from the edges.
 */
@Immutable
internal data class AddMenuAnchor(val end: Dp, val bottom: Dp, val width: Dp = 320.dp)

/** What the add menu shares between its button and its card. */
@Stable
internal class AddMenuState {
    var expanded by mutableStateOf(false)

    /** The bottom of the button in the window, where the card's bottom goes. */
    internal var buttonBottom by mutableFloatStateOf(Float.NaN)

    /**
     * The corners of the button and the card while one turns into the other: the button's own
     * corners at rest, the card's when open, so the button never turns round on its way.
     */
    internal var cornerRadius: State<Dp> = mutableStateOf(BUTTON_CORNER)

    /** One shape for both ends of the transition, its radius read as it animates. */
    internal val shape: Shape = object : Shape {
        override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
            RoundedCornerShape(cornerRadius.value).createOutline(size, layoutDirection, density)
    }

    fun open() {
        expanded = true
    }

    fun close() {
        expanded = false
    }
}

@Composable
internal fun rememberAddMenuState(): AddMenuState {
    val state = remember { AddMenuState() }
    state.cornerRadius = animateDpAsState(
        targetValue = if (state.expanded) CARD_CORNER else BUTTON_CORNER,
        animationSpec = tween(ADD_MENU_ANIMATION_MILLIS, easing = FastOutSlowInEasing),
        label = "addMenuCorner",
    )
    return state
}

/** How long the button takes to become the card, and back. */
const val ADD_MENU_ANIMATION_MILLIS = 220

private const val ADD_MENU_KEY = "addMenu"

// The corners of Material's FAB, kept as they are.
private val BUTTON_CORNER = 16.dp
private val CARD_CORNER = 28.dp

@OptIn(ExperimentalSharedTransitionApi::class)
private val MENU_BOUNDS = BoundsTransform { _, _ ->
    tween(ADD_MENU_ANIMATION_MILLIS, easing = FastOutSlowInEasing)
}

private fun <T> menuTween() = tween<T>(ADD_MENU_ANIMATION_MILLIS, easing = FastOutSlowInEasing)

/**
 * The "+" of the documents menu. A tap grows it into [AddMenuCard], where it was (Slack-like):
 * the two share their bounds, so the button stretches into the card and back.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun SharedTransitionScope.AddMenuButton(
    state: AddMenuState,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = !state.expanded,
        enter = fadeIn(menuTween()),
        exit = fadeOut(menuTween()),
        modifier = modifier,
    ) {
        FloatingActionButton(
            modifier = Modifier
                .sharedBounds(
                    rememberSharedContentState(ADD_MENU_KEY),
                    animatedVisibilityScope = this,
                    boundsTransform = MENU_BOUNDS,
                    resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
                    clipInOverlayDuringTransition = OverlayClip(state.shape),
                )
                .onGloballyPositioned { coordinates ->
                    state.buttonBottom = coordinates.positionInRoot().y + coordinates.size.height
                }
                .border(menuBorder(), state.shape)
                .semantics { testTag = ADD_NOTE_TEST_TAG },
            shape = state.shape,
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
 *
 * With an [anchor] (the desktop) the card is a menu in the corner of the button: the screen is not
 * dimmed, since the side menu and the header around it wouldn't be, and Esc closes it too.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun SharedTransitionScope.AddMenuCard(
    state: AddMenuState,
    newDocument: () -> Unit,
    newFolder: () -> Unit,
    newPresentation: (() -> Unit)?,
    modifier: Modifier = Modifier,
    anchor: AddMenuAnchor? = null,
) {
    PresentationEditBackHandler(enabled = state.expanded, onBack = state::close)
    // The bars the app draws around the screen (the bottom navigation) dim with it.
    DimBars(dimmed = state.expanded, onTap = state::close)

    val choose = { action: () -> Unit ->
        state.close()
        action()
    }
    var hostBottom by remember { mutableFloatStateOf(Float.NaN) }
    val density = LocalDensity.current
    // From the bottom of this layer up to the bottom of the button.
    val bottomGap = when {
        anchor != null -> anchor.bottom
        hostBottom.isNaN() || state.buttonBottom.isNaN() -> 16.dp
        else -> with(density) { (hostBottom - state.buttonBottom).coerceAtLeast(0f).toDp() }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coordinates ->
                hostBottom = coordinates.positionInRoot().y + coordinates.size.height
            },
        contentAlignment = if (anchor != null) Alignment.BottomEnd else Alignment.BottomCenter,
    ) {
        AnimatedVisibility(visible = state.expanded, enter = fadeIn(menuTween()), exit = fadeOut(menuTween())) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (anchor == null) Modifier.background(SCREEN_DIM_COLOR) else Modifier)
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
            enter = fadeIn(menuTween()),
            exit = fadeOut(menuTween()),
            modifier = Modifier.padding(start = 16.dp, end = anchor?.end ?: 16.dp, bottom = bottomGap),
        ) {
            val focusRequester = remember { FocusRequester() }
            if (anchor != null) {
                // So Esc reaches the card, and Tab goes to its options.
                LaunchedEffect(Unit) { focusRequester.requestFocus() }
            }

            Surface(
                shape = state.shape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                // The button's border, so it reads as the button grown.
                border = menuBorder(),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .sharedBounds(
                        rememberSharedContentState(ADD_MENU_KEY),
                        animatedVisibilityScope = this,
                        boundsTransform = MENU_BOUNDS,
                        resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
                        clipInOverlayDuringTransition = OverlayClip(state.shape),
                    )
                    .then(
                        if (anchor != null) {
                            Modifier
                                .width(anchor.width)
                                .onKeyEvent { event ->
                                    val isEscape = event.key == Key.Escape
                                    if (isEscape && event.type == KeyEventType.KeyDown) state.close()
                                    isEscape
                                }
                                .focusRequester(focusRequester)
                                .focusable()
                        } else {
                            Modifier.fillMaxWidth()
                        }
                    )
                    .testTag("AddMenu.card"),
            ) {
                Column(modifier = Modifier.padding(vertical = 8.dp)) {
                    AddMenuSection(WrStrings.addMenuContent())
                    AddMenuRow(WrStrings.document(), WrIcons.file, "AddMenu.document") { choose(newDocument) }
                    if (newPresentation != null) {
                        AddMenuRow(WrStrings.paAddPresentation(), WrIcons.presentation, "AddMenu.presentation") {
                            choose(newPresentation)
                        }
                    }
                    AddMenuSection(WrStrings.addMenuOrganization())
                    AddMenuRow(WrStrings.folder(), WrIcons.folder, "AddMenu.folder") { choose(newFolder) }
                }
            }
        }
    }
}

/** The one border of the button and the card: the one of the documents' cards. */
@Composable
private fun menuBorder() = BorderStroke(1.dp, WriteopiaTheme.colorScheme.cardBorder)

/** The title of a group of rows ("Content", "Organization"). */
@Composable
private fun AddMenuSection(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp),
    )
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
        // Android draws them like the other icons of the app, not in the accent color.
        val accent = addMenuIconsInAccent()
        val iconColor = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        val circleColor = if (accent) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
        }
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(circleColor),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(text = text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}
