package io.writeopia.auth.spacechoice

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import io.writeopia.auth.onboarding.COMPACT_WIDTH
import io.writeopia.auth.onboarding.CloudIcon
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.WrTheme
import io.writeopia.designsystem.components.WrBrandMark
import io.writeopia.designsystem.components.WrButton
import io.writeopia.designsystem.components.WrButtonKind
import io.writeopia.designsystem.components.WrIconTile
import io.writeopia.designsystem.components.WrPill
import io.writeopia.designsystem.components.WrPillKind
import io.writeopia.designsystem.components.WrSystemBars
import io.writeopia.designsystem.components.WrTitleBlock
import io.writeopia.designsystem.components.wrElevation
import io.writeopia.resources.WrStrings
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

const val PRIVATE_SPACE_CARD_TAG = "onboarding.space.private"
const val OPEN_SPACE_CARD_TAG = "onboarding.space.open"

private enum class HeldSpace { NONE, PRIVATE, OPEN }

/** Longer than this, a press is a hold (the preview), not a tap. Like the iPhone's. */
private const val HOLD_MILLIS = 400L

/**
 * "Choose your space", after the native apps: the private (offline) space or the
 * open (connected) space.
 *
 * A tap on a card enters. Holding it previews it, like the pointer over a card on the Mac: the
 * card lights up, the other dims, and the lantern above the screen swings to it. Holding the
 * private space turns the whole room dark, status bar included, "nothing ever leaves the room".
 *
 * Phones get one row per space, so both fit on the first screen; tablets and phones on their side
 * get the two cards side by side.
 */
@Composable
fun SpaceChoiceScreen(
    darkTheme: Boolean,
    onOfflineSelected: () -> Unit,
    onOnlineSelected: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var held by remember { mutableStateOf(HeldSpace.NONE) }
    var lanternX by remember { mutableFloatStateOf(Float.NaN) }
    val centers = remember { mutableMapOf<HeldSpace, Float>() }
    val darkRoom = held == HeldSpace.PRIVATE

    fun hold(space: HeldSpace, isHeld: Boolean) {
        if (isHeld) {
            held = space
            centers[space]?.let { lanternX = it }
        } else if (held == space) {
            held = HeldSpace.NONE
            lanternX = Float.NaN
        }
    }

    WrTheme(darkTheme = darkTheme || darkRoom) {
        WrSystemBars(darkBackground = darkTheme || darkRoom)

        val background by animateColorAsState(WrTheme.colors.bgApp, tween(350))

        BoxWithConstraints(
            modifier = modifier
                .fillMaxSize()
                .background(background)
                .lantern(held = held, pointerX = lanternX, isDark = darkTheme || darkRoom)
        ) {
            val isCompact = maxWidth < COMPACT_WIDTH

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    // On a tablet the choice sits in the middle of the screen, scrolling when it
                    // doesn't fit; a phone keeps it at the top.
                    .heightIn(min = maxHeight)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(if (isCompact) WrTheme.space.s300 else WrTheme.space.s500),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = if (isCompact) Arrangement.Top else Arrangement.Center
            ) {
                Column(
                    modifier = Modifier.widthIn(max = if (isCompact) 640.dp else 1024.dp).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(if (isCompact) WrTheme.space.s300 else WrTheme.space.s400)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(WrTheme.space.s300)) {
                        WrBrandMark(size = if (isCompact) 32.dp else 40.dp)
                        WrTitleBlock(
                            eyebrow = WrStrings.chooseYourSpace(),
                            title = WrStrings.whereWritingToday(),
                            subtitle = WrStrings.onboardingChooseSpaceSubtitle(),
                            titleStyle = if (isCompact) WrTheme.type.headingXl else WrTheme.type.displayLarge,
                        )
                    }

                    val privateCard = @Composable { cardModifier: Modifier ->
                        SpaceCard(
                            modifier = cardModifier
                                .testTag(PRIVATE_SPACE_CARD_TAG)
                                // The preview (lantern on it) reads as selected.
                                .semantics { selected = held == HeldSpace.PRIVATE }
                                .onGloballyPositioned { centers[HeldSpace.PRIVATE] = it.boundsInRoot().center.x },
                            row = isCompact,
                            eyebrow = WrStrings.onboardingPrivateSpace(),
                            title = WrStrings.privateSpaceTitle(),
                            description = WrStrings.onboardingPrivateSpaceDescription(),
                            icon = WrIcons.lock,
                            accent = false,
                            status = WrStrings.onboardingStatusOffline(),
                            statusKind = WrPillKind.NEUTRAL,
                            actionTitle = WrStrings.onboardingEnterPrivateSpace(),
                            footnote = WrStrings.onboardingNoAccountNeeded(),
                            isHighlighted = held == HeldSpace.PRIVATE,
                            isDimmed = held == HeldSpace.OPEN,
                            onHold = { hold(HeldSpace.PRIVATE, it) },
                            onClick = onOfflineSelected,
                        )
                    }
                    val openCard = @Composable { cardModifier: Modifier ->
                        SpaceCard(
                            modifier = cardModifier
                                .testTag(OPEN_SPACE_CARD_TAG)
                                // The preview (lantern on it) reads as selected.
                                .semantics { selected = held == HeldSpace.OPEN }
                                .onGloballyPositioned { centers[HeldSpace.OPEN] = it.boundsInRoot().center.x },
                            row = isCompact,
                            eyebrow = WrStrings.onboardingOpenSpace(),
                            title = WrStrings.openSpaceTitle(),
                            description = WrStrings.onboardingOpenSpaceDescription(),
                            icon = CloudIcon,
                            accent = true,
                            status = WrStrings.onboardingStatusConnected(),
                            statusKind = WrPillKind.SUCCESS,
                            actionTitle = WrStrings.onboardingEnterOpenSpace(),
                            footnote = WrStrings.onboardingSignInOrCreate(),
                            isHighlighted = held == HeldSpace.OPEN,
                            isDimmed = held == HeldSpace.PRIVATE,
                            onHold = { hold(HeldSpace.OPEN, it) },
                            onClick = onOnlineSelected,
                        )
                    }

                    if (isCompact) {
                        Column(verticalArrangement = Arrangement.spacedBy(WrTheme.space.s200)) {
                            privateCard(Modifier.fillMaxWidth())
                            openCard(Modifier.fillMaxWidth())
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s300)
                        ) {
                            privateCard(Modifier.weight(1f).fillMaxHeight())
                            openCard(Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                }
            }
        }
    }
}

/**
 * One space. The whole card is the button: a tap enters; holding it ([HOLD_MILLIS]) previews it
 * through [onHold] for as long as the finger stays, and lifting it then only ends the preview.
 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun SpaceCard(
    modifier: Modifier,
    row: Boolean,
    eyebrow: String,
    title: String,
    description: String,
    icon: ImageVector,
    accent: Boolean,
    status: String,
    statusKind: WrPillKind,
    actionTitle: String,
    footnote: String,
    isHighlighted: Boolean,
    isDimmed: Boolean,
    onHold: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    val colors = WrTheme.colors
    val shape = RoundedCornerShape(WrTheme.radius.xl)
    val interaction = remember { MutableInteractionSource() }
    val isPressed by interaction.collectIsPressedAsState()
    // Whether the press that just ended became a hold: its own click is dropped, once. A press
    // that is cancelled (the finger slid off) brings no click, so it clears this at once.
    var pressWasHold by remember { mutableStateOf(false) }
    var previewing by remember { mutableStateOf(false) }
    val currentOnHold by rememberUpdatedState(onHold)

    LaunchedEffect(interaction) {
        var holdJob: Job? = null

        fun endPreview() {
            holdJob?.cancel()
            if (previewing) {
                previewing = false
                currentOnHold(false)
            }
        }
        interaction.interactions.collect { event ->
            when (event) {
                is PressInteraction.Press -> {
                    pressWasHold = false
                    holdJob?.cancel()
                    holdJob = launch {
                        delay(HOLD_MILLIS)
                        pressWasHold = true
                        previewing = true
                        currentOnHold(true)
                    }
                }
                is PressInteraction.Release -> endPreview()
                is PressInteraction.Cancel -> {
                    endPreview()
                    pressWasHold = false
                }
            }
        }
    }

    // A card that leaves mid-preview (the layout switched between rows and cards) ends it.
    DisposableEffect(Unit) {
        onDispose { if (previewing) currentOnHold(false) }
    }

    val borderColor by animateColorAsState(if (isHighlighted) colors.accent else colors.borderDefault, tween(200))
    val borderWidth by animateDpAsState(if (isHighlighted) 2.dp else 1.dp, tween(200))
    val alpha by animateFloatAsState(if (isDimmed) 0.6f else 1f, tween(200))
    val pressScale by animateFloatAsState(if (isPressed) 0.98f else 1f, tween(150))
    val eyebrowColor = if (accent) colors.accent else colors.textTertiary

    Box(
        modifier = modifier
            .scale(pressScale)
            .alpha(alpha)
            .wrElevation(shape, raised = !isHighlighted)
            .clip(shape)
            .background(colors.bgRaised, shape)
            .border(borderWidth, borderColor, shape)
            .clickable(
                interactionSource = interaction,
                indication = ripple(color = colors.accent),
                role = Role.Button,
                onClickLabel = actionTitle,
            ) {
                if (pressWasHold) pressWasHold = false else onClick()
            }
            .padding(WrTheme.space.s300)
    ) {
        if (row) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s200)
                    ) {
                        WrIconTile(icon = icon, accent = accent)
                        Column(verticalArrangement = Arrangement.spacedBy(WrTheme.space.s50)) {
                            Text(eyebrow.uppercase(), style = WrTheme.type.overline, color = eyebrowColor)
                            Text(title, style = WrTheme.type.headingSmall.copy(lineBreak = LineBreak.Heading), color = colors.textPrimary)
                        }
                    }
                    Spacer(Modifier.height(WrTheme.space.s200))
                    Text(description, style = WrTheme.type.bodySmall, color = colors.textSecondary)
                    Spacer(Modifier.height(WrTheme.space.s200))
                    FlowRow(
                        itemVerticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s100),
                        verticalArrangement = Arrangement.spacedBy(WrTheme.space.s50)
                    ) {
                        WrPill(status, statusKind)
                        Text(footnote, style = WrTheme.type.bodySmall, color = colors.textTertiary)
                    }
                }
                Spacer(Modifier.size(WrTheme.space.s200))
                Icon(
                    imageVector = WrIcons.smallArrowRight,
                    contentDescription = null,
                    tint = if (isHighlighted) colors.accent else colors.iconSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        } else {
            Column(modifier = Modifier.fillMaxHeight()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WrIconTile(icon = icon, accent = accent)
                    Spacer(Modifier.weight(1f))
                    WrPill(status, statusKind)
                }
                Spacer(Modifier.height(WrTheme.space.s300))
                WrTitleBlock(
                    eyebrow = eyebrow,
                    title = title,
                    subtitle = description,
                    eyebrowColor = eyebrowColor,
                    titleStyle = WrTheme.type.headingLarge.copy(lineBreak = LineBreak.Heading),
                )
                Spacer(Modifier.height(WrTheme.space.s400))
                Spacer(Modifier.weight(1f))
                // Only drawn: the card itself is the button.
                WrButton(
                    text = actionTitle,
                    onClick = null,
                    kind = if (isHighlighted) WrButtonKind.PRIMARY else WrButtonKind.SECONDARY,
                    fillsWidth = true,
                )
                Text(
                    footnote,
                    style = WrTheme.type.bodySmall,
                    color = colors.textTertiary,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = WrTheme.space.s100)
                )
            }
        }
    }
}

/**
 * A lantern hanging above the screen, like the Apple apps: only its glow reaches the screen,
 * brightest at the top and fading down, with the bottom of the room in shade. At rest it hangs in
 * the middle, dimmed; over a held open space it brightens and swings to it; over the private space
 * the room is dark and only a narrow, faint beam is left.
 */
@Composable
private fun Modifier.lantern(held: HeldSpace, pointerX: Float, isDark: Boolean): Modifier =
    this.then(lanternModifier(held, pointerX, isDark))

@Composable
private fun lanternModifier(held: HeldSpace, pointerX: Float, isDark: Boolean): Modifier {
    val intensity by animateFloatAsState(
        when (held) {
            HeldSpace.NONE -> 0.7f
            HeldSpace.OPEN -> 1f
            HeldSpace.PRIVATE -> 0.16f
        },
        tween(350)
    )
    val widthFactor by animateFloatAsState(
        when (held) {
            HeldSpace.NONE -> 1.2f
            HeldSpace.OPEN -> 0.9f
            HeldSpace.PRIVATE -> 0.45f
        },
        tween(350)
    )
    val shade by animateFloatAsState(
        when {
            held == HeldSpace.PRIVATE -> 0.45f
            isDark -> 0.3f
            held == HeldSpace.OPEN -> 0.16f
            else -> 0.09f
        },
        tween(350)
    )
    val xFraction by animateFloatAsState(if (pointerX.isNaN()) -1f else pointerX, tween(600))
    val glow = if (isDark) Color(0xFFD9D9D9) else Color.White

    return Modifier.drawBehind {
        drawRect(
            Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0f), Color.Black.copy(alpha = shade)))
        )
        val centerX = if (xFraction < 0f) size.width / 2f else xFraction.coerceIn(0f, size.width)
        val beam = Size(size.width * widthFactor, size.height * 1.3f)
        // An ellipse of light whose top half is above the screen.
        scale(scaleX = beam.width / beam.height, scaleY = 1f, pivot = Offset(centerX, 0f)) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        glow.copy(alpha = 0.95f * intensity),
                        glow.copy(alpha = 0.4f * intensity),
                        Color.Transparent
                    ),
                    center = Offset(centerX, 0f),
                    radius = beam.height / 2f
                ),
                radius = beam.height / 2f,
                center = Offset(centerX, 0f)
            )
        }
    }
}
