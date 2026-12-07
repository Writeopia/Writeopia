package io.writeopia.auth.onboarding

import androidx.compose.foundation.background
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
import io.writeopia.designsystem.WrTheme
import io.writeopia.designsystem.components.WrCard
import io.writeopia.designsystem.components.WrSystemBars

/** Below this width an onboarding step is the whole screen (a phone); above it, a card. */
val COMPACT_WIDTH: Dp = 600.dp

/**
 * A full-screen onboarding step.
 *
 * The way back is Android's: the top app bar's arrow ([back]), next to the system back. On a
 * phone (narrower than [COMPACT_WIDTH]) the step fills the screen on the raised background
 * and the [footer] (the main action) follows the content; the keyboard pushes the step up so the
 * focused field stays in sight. On a tablet or a phone on its side the step sits in a card under
 * the bar, at most [width] wide, anchored at the top like iPad's.
 *
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingFrame(
    modifier: Modifier = Modifier,
    back: (() -> Unit)? = null,
    backDescription: String = "Back",
    title: String? = null,
    width: Dp = 520.dp,
    actions: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isCompact = maxWidth < COMPACT_WIDTH
        val background = if (isCompact) WrTheme.colors.bgRaised else WrTheme.colors.bgApp

        WrSystemBars(darkBackground = WrTheme.colors.isDark)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(background)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .imePadding()
        ) {
            if (back != null || title != null || actions != null) {
                TopAppBar(
                    title = {
                        if (title != null) {
                            Text(text = title, style = WrTheme.type.headingSmall, color = WrTheme.colors.textPrimary)
                        }
                    },
                    navigationIcon = {
                        if (back != null) {
                            IconButton(onClick = back) {
                                Icon(
                                    imageVector = WrIcons.arrowBack,
                                    contentDescription = backDescription,
                                    tint = WrTheme.colors.iconPrimary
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
                                .padding(top = if (back != null) WrTheme.space.s100 else WrTheme.space.s300, bottom = WrTheme.space.s300)
                        ) {
                            content()
                            if (footer != null) {
                                Spacer(Modifier.height(WrTheme.space.s300))
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(WrTheme.space.s100),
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
                                .padding(horizontal = WrTheme.space.s300, vertical = WrTheme.space.s400),
                            contentAlignment = Alignment.Center
                        ) {
                            WrCard(modifier = Modifier.widthIn(max = width)) {
                                content()
                                if (footer != null) {
                                    Spacer(Modifier.height(WrTheme.space.s300))
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(WrTheme.space.s100),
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

/** A full-screen state of a step (loading, waiting): centered, no card. */
@Composable
fun CenteredStep(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // Same background as the other steps: raised on a phone, the app's on a tablet.
        val background = if (maxWidth < COMPACT_WIDTH) WrTheme.colors.bgRaised else WrTheme.colors.bgApp
        CenteredContent(Modifier.fillMaxSize().background(background), content)
    }
}

@Composable
private fun CenteredContent(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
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
                .padding(WrTheme.space.s300),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.widthIn(max = 440.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(WrTheme.space.s200),
                content = content
            )
        }
    }
}

/** 20 dp, the readable margin of a phone step (16 + 4, like the Apple apps). */
private val COMPACT_MARGIN = 20.dp
