package io.writeopia.auth.spacechoice

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import io.writeopia.common.utils.download.DownloadState
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.controller.LocalAiConfigController
import io.writeopia.designsystem.WrTheme
import io.writeopia.designsystem.buttons.WrButton
import io.writeopia.designsystem.buttons.WrButtonKind
import io.writeopia.designsystem.buttons.WrButtonSize
import io.writeopia.designsystem.cards.WrOptionCard
import io.writeopia.designsystem.cards.WrOptionIconStyle
import io.writeopia.designsystem.feedback.WrPill
import io.writeopia.designsystem.feedback.WrPillKind
import io.writeopia.designsystem.feedback.WrProgressBar
import io.writeopia.designsystem.feedback.WrSpinner
import io.writeopia.designsystem.feedback.WrStatusBanner
import io.writeopia.designsystem.layout.WrOnboardingScreen
import io.writeopia.designsystem.typography.WrTitleBlock
import io.writeopia.localaiconfig.ui.LocalAiManualConfiguration
import io.writeopia.model.LocalAiWizardState
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.ui.LocalAiWizardDialog

/**
 * First setup step of the private space (desktop): the local AI, like the native apps'
 * `LocalAiSetupView`, with no way back: the private space is already chosen. Continue opens "Configure local AI" while there is no model yet; only Skip
 * leaves the step without a working AI.
 */
@Composable
fun LocalAiSetupScreen(
    controller: LocalAiConfigController,
    onContinueClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val models by controller.modelsForUrl.collectAsState()
    val selectedModel by controller.localAiSelectedModelState.collectAsState()
    val wizard by controller.wizardState.collectAsState()
    val download by controller.downloadModelState.collectAsState()

    LaunchedEffect(Unit) {
        if (models is ResultData.Idle) controller.retryModels()
    }

    val detecting = wizard is LocalAiWizardState.DetectingProviders
    val downloading = download is ResultData.Loading || download is ResultData.InProgress
    val configured = (models as? ResultData.Complete)?.data?.contains(selectedModel) == true &&
        selectedModel.isNotBlank()
    val loadingModels = models is ResultData.Loading

    WrOnboardingScreen(
        modifier = modifier,
        width = WrTheme.size.dialogMd,
        footerSpacing = WrTheme.space.s300,
        footer = {
            WrButton(
                text = WrStrings.obContinue(),
                onClick = {
                    if (!configured && !downloading) controller.openWizard() else onContinueClick()
                },
                kind = WrButtonKind.PRIMARY,
                fillsWidth = true,
                // While the installed models load, whether the local AI is ready isn't known yet.
                enabled = !detecting && !loadingModels,
                modifier = Modifier.testTag("Setup.ai.continue")
            )
            // Goes on without configuring anything now: it can be done in Settings.
            WrButton(
                text = WrStrings.obSkipSetUpLater(),
                onClick = {
                    controller.closeWizard()
                    onContinueClick()
                },
                kind = WrButtonKind.GHOST,
                fillsWidth = true,
                modifier = Modifier.testTag("Setup.ai.skip")
            )
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(WrTheme.space.s300)) {
            WrTitleBlock(
                title = WrStrings.obSetUpAi(),
                eyebrow = WrStrings.obSetupStep1(),
                subtitle = WrStrings.obSetUpAiSubtitle()
            )

            Column(verticalArrangement = Arrangement.spacedBy(WrTheme.space.s150)) {
                WrOptionCard(
                    title = WrStrings.obLocalAi(),
                    description = WrStrings.obLocalAiDesc(),
                    icon = WrIcons.ai,
                    iconStyle = WrOptionIconStyle.AI,
                    selected = true,
                    onSelect = {},
                    status = {
                        when {
                            detecting -> WrPill(WrStrings.obDetecting(), WrPillKind.INFO)
                            downloading -> WrPill(WrStrings.obDownloading(), WrPillKind.INFO)
                            configured -> WrPill(WrStrings.obReady(), WrPillKind.SUCCESS)
                            else -> WrPill(WrStrings.obNotConfigured(), WrPillKind.NEUTRAL)
                        }
                    },
                    meta = when {
                        detecting -> WrStrings.obLookingForLocalAi()
                        configured || downloading -> selectedModel.takeIf { it.isNotBlank() }
                        else -> null
                    },
                    modifier = Modifier.testTag("Setup.ai.local"),
                    action = {
                        WrButton(
                            text = WrStrings.obConfigure(),
                            onClick = controller::openWizard,
                            size = WrButtonSize.MEDIUM,
                            // One download at a time: the wizard would start a second one.
                            enabled = wizard is LocalAiWizardState.Closed && !downloading,
                            modifier = Modifier.testTag("Setup.ai.configure")
                        )
                    }
                )

                DownloadProgress(download)

                ManualConfiguration(controller)
            }
        }
    }

    // Once the model picked in the wizard is downloading, go on: the download continues in the
    // app as an AI task, with its progress next to the other AI tasks.
    LocalAiWizardDialog(
        wizardState = controller.wizardState,
        onClose = controller::closeWizard,
        onSelectProviderAndModel = { providerUrl, modelName ->
            controller.selectProviderAndModel(providerUrl, modelName, onContinueClick)
        },
        onRetry = controller::openWizard
    )
}

@Composable
private fun DownloadProgress(download: ResultData<DownloadState>) {
    when (download) {
        is ResultData.Loading -> WrStatusBanner(WrStrings.obPreparingDownload())

        is ResultData.InProgress -> {
            val progress = download.data
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(WrTheme.colors.bgSubtle, RoundedCornerShape(WrTheme.radius.lg))
                    .padding(WrTheme.space.s200),
                verticalArrangement = Arrangement.spacedBy(WrTheme.space.s100)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WrTheme.space.s100)) {
                    WrSpinner(size = WrTheme.size.iconSm)
                    Text(
                        WrStrings.obDownloadingModel(progress.title),
                        style = WrTheme.type.labelMedium,
                        color = WrTheme.colors.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Text(progress.info, style = WrTheme.type.bodySmall, color = WrTheme.colors.textTertiary)
                }
                WrProgressBar(value = progress.percentage)
                Text(WrStrings.obDownloadInBackground(), style = WrTheme.type.bodySmall, color = WrTheme.colors.textTertiary)
            }
        }

        is ResultData.Error -> Text(
            WrStrings.obDownloadError(download.exception?.message.orEmpty()),
            style = WrTheme.type.bodySmall,
            color = WrTheme.colors.danger
        )

        is ResultData.Idle, is ResultData.Complete -> Unit
    }
}

@Composable
private fun ManualConfiguration(controller: LocalAiConfigController) {
    var expanded by remember { mutableStateOf(false) }

    Column(modifier = Modifier.padding(top = WrTheme.space.s50)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(WrTheme.radius.md))
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(vertical = WrTheme.space.s100)
                .testTag("Setup.ai.manual"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(WrStrings.obManualConfiguration(), style = WrTheme.type.labelMedium, color = WrTheme.colors.textSecondary)
            Spacer(Modifier.weight(1f))
            Icon(
                imageVector = if (expanded) WrIcons.smallArrowUp else WrIcons.smallArrowDown,
                contentDescription = null,
                tint = WrTheme.colors.iconSecondary,
                modifier = Modifier.size(WrTheme.size.iconSm)
            )
        }

        AnimatedVisibility(visible = expanded) {
            LocalAiManualConfiguration(controller = controller)
        }
    }
}
