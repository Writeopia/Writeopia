package io.writeopia.auth.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.writeopia.designsystem.buttons.WrBackButton
import io.writeopia.designsystem.buttons.WrBackButtonInset
import io.writeopia.designsystem.buttons.WrBackLink
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.designsystem.cards.WrCard
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.designsystem.WrSpacing

/** The way back of an onboarding step: its title ("Choose space", "Back") and what it does. */
internal class OnboardingBack(val title: String, val onClick: () -> Unit)

/** Narrower than this, a step is the whole screen (a phone); wider, a card in the window. */
internal val OnboardingCompactWidth: Dp = 600.dp

/**
 * A full-window onboarding step, like the native apps' `OnboardingScreen`: the app background,
 * an optional way back at the top and a card of [width] in the middle. Scrolls when the window
 * is short, and keeps above the keyboard.
 *
 * Where the width is compact (a phone) there is no card: the step fills the screen on the
 * raised background, anchored at the top, and the [footer] (the main action) comes right after
 * the content. Elsewhere the footer ends the card.
 *
 * [topEnd] is a small action in the top right corner: of the step on a phone, where it shares
 * the first line with the content, of the window elsewhere.
 */
@Composable
internal fun OnboardingScreen(
    modifier: Modifier = Modifier,
    width: Dp = 520.dp,
    back: OnboardingBack? = null,
    topEnd: (@Composable () -> Unit)? = null,
    footerSpacing: Dp = WrSpacing.s200,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = WriteopiaTheme.palette

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val compact = maxWidth < OnboardingCompactWidth

        if (compact) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.bgRaised)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = WrSpacing.s200 + WrSpacing.s50, vertical = WrSpacing.s300)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (back != null) {
                        BackButton(back, modifier = Modifier.padding(bottom = WrSpacing.s100))
                    }
                    content()
                    if (footer != null) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(top = footerSpacing + WrSpacing.s100),
                            verticalArrangement = Arrangement.spacedBy(WrSpacing.s100),
                            content = footer
                        )
                    }
                }
                if (topEnd != null) {
                    // The icon itself lines up with the content's edge.
                    Box(Modifier.align(Alignment.TopEnd).offset(x = WrBackButtonInset, y = -WrBackButtonInset)) {
                        topEnd()
                    }
                }
            }
        } else {
            val windowHeight = maxHeight
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.bgApp)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
            ) {
                // At least the window's height, so the card sits in the middle.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = windowHeight)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(WrSpacing.s300)
                ) {
                    // The way back keeps the window's top corner, like the design.
                    if (back != null) {
                        BackButton(back, modifier = Modifier.align(Alignment.TopStart))
                    }
                    if (topEnd != null) {
                        Box(Modifier.align(Alignment.TopEnd)) { topEnd() }
                    }

                    WrCard(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(vertical = if (back != null || topEnd != null) WrSpacing.s600 else WrSpacing.s300)
                            .widthIn(max = width)
                    ) {
                        if (footer != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(footerSpacing)) {
                                Column(content = content)
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(WrSpacing.s100),
                                    content = footer
                                )
                            }
                        } else {
                            content()
                        }
                    }
                }
            }
        }
    }
}

/**
 * The desktop writes the way back out ("Back", "Choose space"), like the Mac app; touch screens
 * show the arrow alone, its label read by screen readers.
 */
@Composable
private fun BackButton(back: OnboardingBack, modifier: Modifier) {
    if (LocalPlatform.current == PlatformType.DESKTOP) {
        WrBackLink(back.title, back.onClick, modifier = modifier)
    } else {
        // The arrow itself lines up with the content's edge.
        WrBackButton(
            back.title,
            back.onClick,
            modifier = modifier.offset(x = -WrBackButtonInset, y = -WrBackButtonInset)
        )
    }
}
