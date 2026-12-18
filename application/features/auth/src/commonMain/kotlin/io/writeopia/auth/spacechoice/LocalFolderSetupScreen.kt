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
import io.writeopia.designsystem.WrTheme
import io.writeopia.designsystem.buttons.WrButton
import io.writeopia.designsystem.buttons.WrButtonKind
import io.writeopia.designsystem.layout.WrBack
import io.writeopia.designsystem.layout.WrOnboardingScreen
import io.writeopia.designsystem.typography.WrTitleBlock
import io.writeopia.resources.WrStrings
import kotlinx.coroutines.flow.StateFlow

/**
 * Second setup step of the private space (desktop): the folder of the computer where the
 * workspace is kept, like the native apps' `LocalFolderSetupView`.
 */
@Composable
fun LocalFolderSetupScreen(
    workplacePathState: StateFlow<String>,
    selectWorkplacePath: (String) -> Unit,
    onContinueClick: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val workplacePath by workplacePathState.collectAsState()

    WrOnboardingScreen(
        modifier = modifier,
        width = WrTheme.size.dialogMd,
        back = WrBack(WrStrings.obBack(), onBack),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(WrTheme.space.s300)) {
            WrTitleBlock(
                title = WrStrings.localFolderSetupTitle(),
                eyebrow = WrStrings.obSetupStep2(),
                subtitle = WrStrings.obFolderSubtitle()
            )

            Column(verticalArrangement = Arrangement.spacedBy(WrTheme.space.s100)) {
                Text(WrStrings.obFolder(), style = WrTheme.type.labelSmall, color = WrTheme.colors.textSecondary)
                FolderPicker(workplacePath, selectWorkplacePath)
            }

            WrButton(
                text = WrStrings.obStartWriting(),
                onClick = onContinueClick,
                kind = WrButtonKind.PRIMARY,
                fillsWidth = true,
                modifier = Modifier.testTag("Setup.folder.continue")
            )
        }
    }
}

/** The whole field is the way to change the folder: the full path and "Choose…" at its end. */
@Composable
private fun FolderPicker(path: String, selectPath: (String) -> Unit) {
    val pickerTitle = WrStrings.localFolderSetupTitle()
    val shape = RoundedCornerShape(WrTheme.radius.md)

    Column(verticalArrangement = Arrangement.spacedBy(WrTheme.space.s100)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = WrTheme.size.controlLg)
                .clip(shape)
                .background(WrTheme.colors.bgHover, shape)
                .clickable(role = Role.Button) {
                    // Straight to the system's folder picker; nothing changes when it is cancelled.
                    directoryChooserSave(pickerTitle)?.let(selectPath)
                }
                .padding(horizontal = WrTheme.space.s150, vertical = WrTheme.space.s100)
                .testTag("Setup.folder.choose"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s100)
        ) {
            Icon(
                WrIcons.folder,
                contentDescription = null,
                tint = WrTheme.colors.iconSecondary,
                modifier = Modifier.size(WrTheme.size.iconSm)
            )
            Text(path, style = WrTheme.type.bodyMedium, color = WrTheme.colors.textPrimary, modifier = Modifier.weight(1f))
            Text(WrStrings.obChooseEllipsis(), style = WrTheme.type.labelMedium, color = WrTheme.colors.accent)
        }

        if (path.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s100)) {
                Icon(WrIcons.check, contentDescription = null, tint = WrTheme.colors.success, modifier = Modifier.size(WrTheme.size.iconSm))
                Text(WrStrings.obReadyToUse(), style = WrTheme.type.bodySmall, color = WrTheme.colors.textTertiary)
            }
        }
    }
}
