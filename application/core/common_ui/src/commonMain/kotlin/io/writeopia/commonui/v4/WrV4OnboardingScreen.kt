package io.writeopia.commonui.v4

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import io.writeopia.common.utils.env.EnvUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.theme.v4.WrV4

/** Below this width an onboarding step is the whole screen (a phone); above it, a card. */
val WR_V4_COMPACT_WIDTH: Dp = 600.dp

/**
 * A full-screen onboarding step on the v4 look.
 *
 * The way back is Android's: the top app bar's arrow ([back]), next to the system back. On a
 * phone (narrower than [WR_V4_COMPACT_WIDTH]) the step fills the screen on the raised background
 * and the [footer] (the main action) follows the content; the keyboard pushes the step up so the
 * focused field stays in sight. On a tablet or a phone on its side the step sits in a card under
 * the bar, at most [width] wide, anchored at the top like iPad's.
 *
 * With a pointer ([LocalWrV4Input], desktop and web) there is no app bar: the way back is a link
 * at the top left of the window, the arrow and [backLabel] (else [backDescription]) like the Mac
 * app's "← Choose space", below the window buttons of macOS, and the card sits in the middle.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WrV4OnboardingScreen(
    modifier: Modifier = Modifier,
    back: (() -> Unit)? = null,
    backDescription: String = "Back",
    backLabel: String? = null,
    title: String? = null,
    width: Dp = 520.dp,
    actions: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isCompact = maxWidth < WR_V4_COMPACT_WIDTH
        val background = if (isCompact) WrV4.colors.bgRaised else WrV4.colors.bgApp

        WrV4SystemBars(darkBackground = WrV4.colors.isDark)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(background)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .imePadding()
        ) {
            if (LocalWrV4Input.current == WrV4Input.POINTER) {
                WrV4PointerBar(
                    back = back,
                    backLabel = backLabel ?: backDescription,
                    title = title,
                    actions = actions,
                )
            } else if (back != null || title != null || actions != null) {
                TopAppBar(
                    title = {
                        if (title != null) {
                            Text(text = title, style = WrV4.type.headingSmall, color = WrV4.colors.textPrimary)
                        }
                    },
                    navigationIcon = {
                        if (back != null) {
                            IconButton(onClick = back) {
                                Icon(
                                    imageVector = WrIcons.arrowBack,
                                    contentDescription = backDescription,
                                    tint = WrV4.colors.iconPrimary
                                )
                            }
                        }
                    },
                    actions = { actions?.invoke(this) },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = background,
                        scrolledContainerColor = background,
                    ),
                )
            } else {
                Spacer(Modifier.windowInsetsPadding(WindowInsets.statusBars))
            }

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val viewportHeight = maxHeight
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                if (isCompact) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = COMPACT_MARGIN)
                            .padding(top = if (back != null) WrV4.space.s100 else WrV4.space.s300, bottom = WrV4.space.s300)
                    ) {
                        content()
                        if (footer != null) {
                            Spacer(Modifier.height(WrV4.space.s300))
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(WrV4.space.s100),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                content = footer
                            )
                        }
                    }
                } else {
                    // On a tablet the card sits in the middle of the screen while it fits,
                    // like the iPad, and scrolls from the top when it doesn't.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = viewportHeight)
                            .padding(horizontal = WrV4.space.s300, vertical = WrV4.space.s400),
                        contentAlignment = Alignment.Center
                    ) {
                        WrV4Card(modifier = Modifier.widthIn(max = width)) {
                            content()
                            if (footer != null) {
                                Spacer(Modifier.height(WrV4.space.s300))
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(WrV4.space.s100),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    content = footer
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

/**
 * The top of a step on desktop and web: "← [backLabel]" at the left, [title] and [actions] at the
 * right. On macOS the window's content runs under the title bar, so the bar starts below it.
 */
@Composable
private fun WrV4PointerBar(
    back: (() -> Unit)?,
    backLabel: String,
    title: String?,
    actions: (@Composable RowScope.() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (EnvUtils.isMacOs()) MAC_TITLE_BAR_HEIGHT else 0.dp)
            .padding(horizontal = WrV4.space.s300, vertical = WrV4.space.s200)
            .heightIn(min = WrV4.size.controlLg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WrV4.space.s100)
    ) {
        if (back != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(WrV4.radius.md))
                    .clickable(role = Role.Button, onClickLabel = backLabel, onClick = back)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .padding(horizontal = WrV4.space.s100, vertical = WrV4.space.s50),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(WrV4.space.s100)
            ) {
                Icon(
                    imageVector = WrIcons.arrowBack,
                    contentDescription = null,
                    tint = WrV4.colors.iconPrimary,
                    modifier = Modifier.size(16.dp)
                )
                Text(text = backLabel, style = WrV4.type.labelMedium, color = WrV4.colors.textPrimary)
            }
        }
        Spacer(Modifier.weight(1f))
        if (title != null) {
            Text(text = title, style = WrV4.type.headingSmall, color = WrV4.colors.textPrimary)
        }
        actions?.invoke(this)
    }
}

/** A full-screen state of a step (loading, waiting): centered, no card. */
@Composable
fun WrV4CenteredStep(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // Same background as the other steps: raised on a phone, the app's on a tablet.
        val background = if (maxWidth < WR_V4_COMPACT_WIDTH) WrV4.colors.bgRaised else WrV4.colors.bgApp
        WrV4CenteredContent(Modifier.fillMaxSize().background(background), content)
    }
}

@Composable
private fun WrV4CenteredContent(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(
        modifier = modifier
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        // Centered while it fits; scrolls when it doesn't (short landscape screen, large text).
        val minHeight = maxHeight
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = minHeight)
                .padding(WrV4.space.s300),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.widthIn(max = 440.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(WrV4.space.s200),
                content = content
            )
        }
    }
}

/** The title bar of a macOS window, which the desktop app draws its content under. */
private val MAC_TITLE_BAR_HEIGHT = 28.dp

/** 20 dp, the readable margin of a phone step (16 + 4, like the Apple apps). */
private val COMPACT_MARGIN = 20.dp
