package io.writeopia.auth.spacechoice

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.WrTheme
import io.writeopia.designsystem.cards.WrSpaceCard
import io.writeopia.designsystem.cards.WrSpaceCardDensity
import io.writeopia.designsystem.feedback.WrPill
import io.writeopia.designsystem.feedback.WrPillKind
import io.writeopia.designsystem.icons.WrBrandMark
import io.writeopia.designsystem.layout.WrCompactWidth
import io.writeopia.designsystem.layout.WrSystemBars
import io.writeopia.designsystem.typography.WrTitleBlock
import io.writeopia.resources.WrStrings
import kotlinx.coroutines.delay

const val PRIVATE_SPACE_CARD_TAG = "privateSpaceCard"
const val OPEN_SPACE_CARD_TAG = "openSpaceCard"

private val OFFLINE_MODELS = listOf("llama3", "mistral", "deepseek-r1")
private val ONLINE_MODELS = listOf("claude", "gemini", "gpt")
private val MAX_CONTENT_WIDTH = 1024.dp
private const val THEME_FADE_MILLIS = 350
private const val LEAVE_GRACE_MILLIS = 200L

private enum class HoveredSpace { NONE, PRIVATE, OPEN }

/**
 * The first screen: the private space (offline, no account) or the open space (signed in,
 * synced), like the native apps' `SpaceChoiceView`. Hovering the private space turns the room
 * dark, holding a card on a touch screen previews it the same way, and a lantern above the
 * window follows the pointer.
 */
@Composable
fun SpaceChoiceScreen(
    modifier: Modifier = Modifier,
    onOfflineSelected: () -> Unit,
    onOnlineSelected: () -> Unit,
) {
    var hovered by remember { mutableStateOf(HoveredSpace.NONE) }
    var pointerX by remember { mutableStateOf<Float?>(null) }
    val cardCenters = remember { mutableStateMapOf<HoveredSpace, Float>() }

    val baseDark = WrTheme.colors.isDark
    val darkFraction by animateFloatAsState(
        targetValue = if (baseDark || hovered == HoveredSpace.PRIVATE) 1f else 0f,
        animationSpec = tween(THEME_FADE_MILLIS)
    )

    WrSystemBars(darkBackground = darkFraction >= 0.5f)

    WrTheme(darkFraction = darkFraction) {
        BoxWithConstraints(
            modifier = modifier
                .fillMaxSize()
                .background(WrTheme.colors.bgApp)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            when (event.type) {
                                PointerEventType.Move, PointerEventType.Enter ->
                                    pointerX = event.changes.firstOrNull()?.position?.x

                                PointerEventType.Exit -> pointerX = null
                            }
                        }
                    }
                }
                .lantern(
                    hovered = hovered,
                    // A touch has no pointer: the lantern swings over the card held.
                    pointerX = pointerX ?: cardCenters[hovered],
                    baseDark = baseDark
                )
        ) {
            val isCompact = maxWidth < WrCompactWidth
            val sideBySide = !isCompact && maxWidth > maxHeight

            val viewportHeight = maxHeight
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    // At least the window's height, so the content sits in its middle and
                    // scrolls only when it is taller.
                    .heightIn(min = viewportHeight)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(
                        horizontal = if (isCompact) (WrTheme.space.s200 + WrTheme.space.s50) else WrTheme.space.s600,
                        vertical = if (isCompact) WrTheme.space.s300 else WrTheme.space.s600
                    ),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(
                    modifier = Modifier.widthIn(max = MAX_CONTENT_WIDTH).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(if (isCompact) WrTheme.space.s300 else WrTheme.space.s500)
                ) {
                    Header(large = !isCompact)

                    val density = if (isCompact) WrSpaceCardDensity.ROW else WrSpaceCardDensity.REGULAR
                    val cards = SpaceCards(
                        hovered = hovered,
                        density = density,
                        onHover = { space, on ->
                            hovered = if (on) {
                                space
                            } else if (hovered == space) {
                                HoveredSpace.NONE
                            } else {
                                hovered
                            }
                        },
                        onPositioned = { space, centerX -> cardCenters[space] = centerX },
                        onOfflineSelected = onOfflineSelected,
                        onOnlineSelected = onOnlineSelected,
                    )

                    if (sideBySide) {
                        Row(
                            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s300)
                        ) {
                            cards.private(Modifier.weight(1f).fillMaxHeight())
                            cards.open(Modifier.weight(1f).fillMaxHeight())
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(
                                if (isCompact) WrTheme.space.s150 else WrTheme.space.s300
                            )
                        ) {
                            cards.private(Modifier.fillMaxWidth())
                            cards.open(Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(large: Boolean) {
    val subtitle = if (LocalPlatform.current == PlatformType.DESKTOP) {
        WrStrings.obSpaceSubtitleDesktop()
    } else {
        WrStrings.obSpaceSubtitleMobile()
    }

    Column(verticalArrangement = Arrangement.spacedBy((WrTheme.space.s200 + WrTheme.space.s50))) {
        WrBrandMark()
        WrTitleBlock(
            title = WrStrings.whereWritingToday(),
            eyebrow = WrStrings.chooseYourSpace(),
            subtitle = subtitle,
            titleStyle = if (large) WrTheme.type.displayLarge else WrTheme.type.headingXl
        )
    }
}

/** The two cards, built once and placed by the layout of the screen. */
private class SpaceCardSlots(
    val private: @Composable (Modifier) -> Unit,
    val open: @Composable (Modifier) -> Unit,
)

@Composable
private fun SpaceCards(
    hovered: HoveredSpace,
    density: WrSpaceCardDensity,
    onHover: (HoveredSpace, Boolean) -> Unit,
    onPositioned: (HoveredSpace, Float) -> Unit,
    onOfflineSelected: () -> Unit,
    onOnlineSelected: () -> Unit,
): SpaceCardSlots {
    val desktop = LocalPlatform.current == PlatformType.DESKTOP
    val regular = density == WrSpaceCardDensity.REGULAR

    return SpaceCardSlots(
        private = { modifier ->
            WrSpaceCard(
                eyebrow = WrStrings.obPrivateSpace(),
                title = WrStrings.obPrivateTitle(),
                description = if (desktop) WrStrings.obPrivateDescDesktop() else WrStrings.obPrivateDescMobile(),
                icon = WrIcons.lock,
                accent = false,
                status = { WrPill(WrStrings.obOffline(), WrPillKind.NEUTRAL) },
                actionTitle = WrStrings.obEnterPrivateSpace(),
                footnote = WrStrings.obNoAccountNeeded(),
                highlighted = hovered == HoveredSpace.PRIVATE,
                dimmed = hovered == HoveredSpace.OPEN,
                onClick = onOfflineSelected,
                models = if (desktop && regular) OFFLINE_MODELS else emptyList(),
                modelsTitle = WrStrings.obAiModels(),
                benefits = if (desktop && regular) {
                    listOf(
                        WrStrings.obPrivateBenefitOffline(),
                        WrStrings.obPrivateBenefitFiles(),
                        WrStrings.obPrivateBenefitAi()
                    )
                } else {
                    emptyList()
                },
                density = density,
                onHoverChange = { onHover(HoveredSpace.PRIVATE, it) },
                modifier = modifier
                    .testTag(PRIVATE_SPACE_CARD_TAG)
                    .onGloballyPositioned { onPositioned(HoveredSpace.PRIVATE, it.boundsInRoot().center.x) }
            )
        },
        open = { modifier ->
            WrSpaceCard(
                eyebrow = WrStrings.obOpenSpace(),
                title = WrStrings.obOpenTitle(),
                description = if (desktop) WrStrings.obOpenDescDesktop() else WrStrings.obOpenDescMobile(),
                icon = WrIcons.cloud,
                accent = true,
                status = { WrPill(WrStrings.obConnected(), WrPillKind.SUCCESS) },
                actionTitle = WrStrings.obEnterOpenSpace(),
                footnote = WrStrings.obSignInOrCreate(),
                highlighted = hovered == HoveredSpace.OPEN,
                dimmed = hovered == HoveredSpace.PRIVATE,
                onClick = onOnlineSelected,
                models = if (desktop && regular) ONLINE_MODELS else emptyList(),
                modelsTitle = WrStrings.obAiModels(),
                benefits = if (desktop && regular) {
                    listOf(
                        WrStrings.obOpenBenefitSync(),
                        WrStrings.obOpenBenefitTeams(),
                        WrStrings.obOpenBenefitPublish()
                    )
                } else {
                    emptyList()
                },
                density = density,
                onHoverChange = { onHover(HoveredSpace.OPEN, it) },
                modifier = modifier
                    .testTag(OPEN_SPACE_CARD_TAG)
                    .onGloballyPositioned { onPositioned(HoveredSpace.OPEN, it.boundsInRoot().center.x) }
            )
        },
    )
}

@Composable
private fun animatedLantern(hovered: HoveredSpace, pointerX: Float?, baseDark: Boolean): LanternState {
    // Crossing the gap between the cards hovers neither for a moment: the light keeps the last
    // card's look for a short while instead of dipping back to rest on the way.
    var shown by remember { mutableStateOf(hovered) }
    LaunchedEffect(hovered) {
        if (hovered == HoveredSpace.NONE) delay(LEAVE_GRACE_MILLIS)
        shown = hovered
    }
    val spec = tween<Float>(THEME_FADE_MILLIS)
    val intensity by animateFloatAsState(
        when (shown) {
            HoveredSpace.NONE -> 0.7f
            HoveredSpace.OPEN -> 1f
            HoveredSpace.PRIVATE -> 0.16f
        },
        spec
    )
    val widthFraction by animateFloatAsState(
        when (shown) {
            HoveredSpace.NONE -> 1.2f
            HoveredSpace.OPEN -> 0.9f
            HoveredSpace.PRIVATE -> 0.45f
        },
        spec
    )
    val heightFraction by animateFloatAsState(
        when (shown) {
            HoveredSpace.NONE -> 1.3f
            HoveredSpace.OPEN -> 1.6f
            HoveredSpace.PRIVATE -> 1.4f
        },
        spec
    )
    val shade by animateFloatAsState(
        when {
            shown == HoveredSpace.PRIVATE -> 0.45f
            baseDark -> 0.3f
            shown == HoveredSpace.OPEN -> 0.16f
            else -> 0.09f
        },
        spec
    )
    // The light stays on the pointer itself, with no delay; only going from the middle to the
    // pointer and back is animated.
    val following = shown != HoveredSpace.NONE && pointerX != null
    val follow by animateFloatAsState(if (following) 1f else 0f, tween(THEME_FADE_MILLIS))
    val lastPointer = remember { mutableStateOf<Float?>(null) }
    if (pointerX != null) lastPointer.value = pointerX

    return LanternState(intensity, widthFraction, heightFraction, shade, lastPointer.value, follow)
}

private class LanternState(
    val intensity: Float,
    val widthFraction: Float,
    val heightFraction: Float,
    val shade: Float,
    val pointerX: Float?,
    /** 0: the light hangs in the middle; 1: it is right over the pointer. */
    val follow: Float,
)

/**
 * A lantern hanging above the window: only its glow reaches the screen, brightest at the top
 * and fading down, with the bottom of the room in shade. Dimmed in the middle at rest; over the
 * open space it brightens and follows the pointer; over the private space only a faint, narrow
 * beam is left, "nothing ever leaves the room".
 */
private fun Modifier.lantern(hovered: HoveredSpace, pointerX: Float?, baseDark: Boolean): Modifier =
    composed {
        val state = animatedLantern(hovered, pointerX, baseDark)
        val glow = if (WrTheme.colors.isDark) Color(0xFFD9D9D9) else Color.White

        drawBehind {
            drawRect(
                Brush.verticalGradient(
                    listOf(Color.Black.copy(alpha = 0f), Color.Black.copy(alpha = state.shade))
                )
            )

            val beam = Size(size.width * state.widthFraction, size.height * state.heightFraction)
            val middle = size.width / 2f
            val pointer = state.pointerX?.coerceIn(0f, size.width) ?: middle
            val centerX = middle + (pointer - middle) * state.follow
            val radius = beam.width / 2f

            // An ellipse: a circle gradient stretched to the beam's height, centred on the top edge.
            scale(scaleX = 1f, scaleY = beam.height / beam.width, pivot = Offset(centerX, 0f)) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            glow.copy(alpha = 0.95f * state.intensity),
                            glow.copy(alpha = 0.4f * state.intensity),
                            glow.copy(alpha = 0f)
                        ),
                        center = Offset(centerX, 0f),
                        radius = radius
                    ),
                    radius = radius,
                    center = Offset(centerX, 0f)
                )
            }
        }
    }
