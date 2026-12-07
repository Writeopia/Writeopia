package io.writeopia.auth.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.writeopia.auth.onboarding.CenteredStep
import io.writeopia.designsystem.WrTheme
import io.writeopia.designsystem.components.WrBrandMark
import io.writeopia.designsystem.components.WrButton
import io.writeopia.designsystem.components.WrButtonKind
import io.writeopia.designsystem.components.WrProgressBar
import io.writeopia.designsystem.components.WrTitleBlock
import io.writeopia.resources.WrStrings

/** The first sync of the chosen workspace, before the documents. */
@Composable
fun WorkspaceSyncScreen(
    darkTheme: Boolean,
    state: WorkspaceSyncState,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    WrTheme(darkTheme = darkTheme) {
        CenteredStep(modifier) {
            when (state) {
                WorkspaceSyncState.SYNCING, WorkspaceSyncState.DONE -> {
                    WrBrandMark()
                    WrTitleBlock(
                        title = WrStrings.workspaceSyncTitle(),
                        subtitle = WrStrings.onboardingSyncSubtitle(),
                        centered = true
                    )
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(WrTheme.space.s100)) {
                        WrProgressBar(value = null, indeterminate = true)
                        Text(WrStrings.onboardingBringingDocuments(), style = WrTheme.type.bodySmall, color = WrTheme.colors.textSecondary)
                    }
                    WrButton(
                        text = WrStrings.workspaceSyncInBackground(),
                        onClick = onContinue,
                        kind = WrButtonKind.PRIMARY,
                        fillsWidth = true,
                        modifier = Modifier.testTag("onboarding.sync.continue")
                    )
                }

                WorkspaceSyncState.FAILED -> {
                    Box(
                        modifier = Modifier.size(48.dp).background(WrTheme.colors.warningSubtle, RoundedCornerShape(WrTheme.radius.lg)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("!", style = WrTheme.type.headingMedium, color = WrTheme.colors.warning, textAlign = TextAlign.Center)
                    }
                    WrTitleBlock(
                        title = WrStrings.onboardingSyncFailedTitle(),
                        subtitle = WrStrings.onboardingSyncFailedSubtitle(),
                        centered = true
                    )
                    WrButton(
                        text = WrStrings.workspaceSyncContinue(),
                        onClick = onContinue,
                        kind = WrButtonKind.PRIMARY,
                        fillsWidth = true,
                        modifier = Modifier.testTag("onboarding.sync.continue")
                    )
                }
            }
        }
    }
}
