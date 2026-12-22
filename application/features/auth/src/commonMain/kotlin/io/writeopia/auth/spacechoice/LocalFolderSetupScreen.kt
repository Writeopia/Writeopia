package io.writeopia.auth.spacechoice

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.common.utils.file.directoryChooserSave
import io.writeopia.designsystem.buttons.WrButton
import io.writeopia.designsystem.buttons.WrButtonKind
import io.writeopia.auth.ui.OnboardingBack
import io.writeopia.auth.ui.OnboardingScreen
import io.writeopia.designsystem.typography.WrTitleBlock
import io.writeopia.resources.WrStrings
import kotlinx.coroutines.flow.StateFlow
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.designsystem.WrTypography
import io.writeopia.designsystem.WrSpacing
import io.writeopia.designsystem.WrRadii
import io.writeopia.designsystem.WrSizes

/**
 * Second setup step of the private space (desktop): the folder of the computer where the
 * workspace is kept, like the native apps' `LocalFolderSetupView`.
 */
@Composable
fun LocalFolderSetupScreen(
    workplacePathState: StateFlow<String>,
    savedPathState: StateFlow<String?>,
    selectWorkplacePath: (String) -> Unit,
    onContinueClick: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val workplacePath by workplacePathState.collectAsState()
    val savedPath by savedPathState.collectAsState()

    OnboardingScreen(
        modifier = modifier,
        width = WrSizes.dialogMd,
        back = OnboardingBack(WrStrings.obBack(), onBack),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s300)) {
            WrTitleBlock(
                title = WrStrings.localFolderSetupTitle(),
                eyebrow = WrStrings.obSetupStep2(),
                subtitle = WrStrings.obFolderSubtitle()
            )

            Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s100)) {
                Text(WrStrings.obFolder(), style = WrTypography.labelSmall, color = WriteopiaTheme.palette.textSecondary)
                FolderPicker(workplacePath, saved = workplacePath.isNotBlank() && savedPath == workplacePath, selectWorkplacePath)
            }

            Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s100)) {
                WrButton(
                    text = WrStrings.obStartWriting(),
                    onClick = onContinueClick,
                    kind = WrButtonKind.PRIMARY,
                    fillsWidth = true,
                    modifier = Modifier.testTag("Setup.folder.continue")
                )
                // Goes on without picking a folder now: it can be chosen later in Settings.
                WrButton(
                    text = WrStrings.obSkipSetUpLater(),
                    onClick = onContinueClick,
                    kind = WrButtonKind.GHOST,
                    fillsWidth = true,
                    modifier = Modifier.testTag("Setup.folder.skip")
                )
            }
        }
    }
}

/** The whole field is the way to change the folder: the full path and "Choose…" at its end. */
@Composable
private fun FolderPicker(path: String, saved: Boolean, selectPath: (String) -> Unit) {
    val pickerTitle = WrStrings.localFolderSetupTitle()
    val shape = RoundedCornerShape(WrRadii.md)

    Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s100)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = WrSizes.controlLg)
                .clip(shape)
                .background(WriteopiaTheme.palette.bgHover, shape)
                .clickable(role = Role.Button) {
                    // Straight to the system's folder picker; nothing changes when it is cancelled.
                    directoryChooserSave(pickerTitle)?.let(selectPath)
                }
                .padding(horizontal = WrSpacing.s150, vertical = WrSpacing.s100)
                .testTag("Setup.folder.choose"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(WrSpacing.s100)
        ) {
            Icon(
                WrIcons.folder,
                contentDescription = null,
                tint = WriteopiaTheme.palette.iconSecondary,
                modifier = Modifier.size(WrSizes.iconSm)
            )
            Text(path, style = WrTypography.bodyMedium, color = WriteopiaTheme.palette.textPrimary, modifier = Modifier.weight(1f))
            Text(WrStrings.obChooseEllipsis(), style = WrTypography.labelMedium, color = WriteopiaTheme.palette.accent)
        }

        // Only once the folder is kept in the configuration.
        if (saved) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WrSpacing.s100)) {
                Icon(
                    WrIcons.check,
                    contentDescription = null,
                    tint = WriteopiaTheme.palette.success,
                    modifier = Modifier.size(WrSizes.iconSm)
                )
                Text(WrStrings.obReadyToUse(), style = WrTypography.bodySmall, color = WriteopiaTheme.palette.textTertiary)
            }
        }
    }
}
