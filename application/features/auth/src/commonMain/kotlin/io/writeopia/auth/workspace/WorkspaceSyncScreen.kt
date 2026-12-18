package io.writeopia.auth.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import io.writeopia.auth.ui.FormWidth
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.buttons.WrButton
import io.writeopia.designsystem.buttons.WrButtonKind
import io.writeopia.designsystem.feedback.WrProgressBar
import io.writeopia.designsystem.icons.WrBrandMark
import io.writeopia.auth.ui.OnboardingScreen
import io.writeopia.designsystem.typography.WrTitleBlock
import io.writeopia.resources.WrStrings
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.designsystem.WrTypography
import io.writeopia.designsystem.WrSpacing
import io.writeopia.designsystem.WrRadii
import io.writeopia.designsystem.WrSizes

/**
 * Brings the workspace just chosen to this device before the documents are shown; the person
 * may go on while it runs.
 */
@Composable
fun WorkspaceSyncScreen(
    state: WorkspaceSyncState,
    workspaceName: String?,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OnboardingScreen(modifier = modifier, width = FormWidth) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(WrSpacing.s300)
        ) {
            when (state) {
                WorkspaceSyncState.SYNCING, WorkspaceSyncState.DONE -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(WrSpacing.s200 + WrSpacing.s50)
                    ) {
                        WrBrandMark()
                        WrTitleBlock(
                            title = WrStrings.workspaceSyncTitle(),
                            subtitle = syncSubtitle(workspaceName),
                            centered = true
                        )
                    }

                    Column(
                        modifier = Modifier.testTag("WorkspaceSync.progress"),
                        verticalArrangement = Arrangement.spacedBy(WrSpacing.s100)
                    ) {
                        // The sync doesn't say how far it is: the bar keeps moving.
                        WrProgressBar(value = null, indeterminate = true)
                        Text(
                            WrStrings.obBringingDocuments(),
                            style = WrTypography.bodySmall,
                            color = WriteopiaTheme.palette.textSecondary,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    WrButton(
                        text = WrStrings.workspaceSyncInBackground(),
                        onClick = onContinue,
                        kind = WrButtonKind.PRIMARY,
                        fillsWidth = true,
                        modifier = Modifier.testTag("WorkspaceSync.continue")
                    )
                }

                WorkspaceSyncState.FAILED -> {
                    Box(
                        modifier = Modifier
                            .size(WrSizes.controlXl)
                            .background(WriteopiaTheme.palette.warningSubtle, RoundedCornerShape(WrRadii.lg)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            WrIcons.warning,
                            contentDescription = null,
                            tint = WriteopiaTheme.palette.warning,
                            modifier = Modifier.size(WrSizes.iconMd)
                        )
                    }

                    WrTitleBlock(
                        title = WrStrings.obSyncFailedTitle(),
                        subtitle = WrStrings.obSyncFailedDesc(),
                        centered = true
                    )

                    WrButton(
                        text = WrStrings.obContinue(),
                        onClick = onContinue,
                        kind = WrButtonKind.PRIMARY,
                        fillsWidth = true,
                        modifier = Modifier.testTag("WorkspaceSync.continue")
                    )
                }
            }
        }
    }
}

/** Names the workspace; the computer on the desktop, the device elsewhere. */
@Composable
private fun syncSubtitle(workspaceName: String?): String = when {
    workspaceName == null -> WrStrings.obSyncSubtitle()
    LocalPlatform.current == PlatformType.DESKTOP -> WrStrings.obSyncSubtitleNamedDesktop(workspaceName)
    else -> WrStrings.obSyncSubtitleNamedMobile(workspaceName)
}
