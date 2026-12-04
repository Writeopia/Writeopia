package io.writeopia.auth.v4

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.writeopia.common.utils.download.DownloadState
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.commonui.v4.WrV4Button
import io.writeopia.commonui.v4.WrV4ButtonKind
import io.writeopia.commonui.v4.WrV4ButtonSize
import io.writeopia.commonui.v4.WrV4ErrorText
import io.writeopia.commonui.v4.WrV4IconTile
import io.writeopia.commonui.v4.WrV4OnboardingScreen
import io.writeopia.commonui.v4.WrV4Pill
import io.writeopia.commonui.v4.WrV4PillKind
import io.writeopia.commonui.v4.WrV4ProgressBar
import io.writeopia.commonui.v4.WrV4StatusBanner
import io.writeopia.commonui.v4.WrV4TitleBlock
import io.writeopia.controller.LocalAiConfigController
import io.writeopia.localaiconfig.ui.LocalAiManualConfiguration
import io.writeopia.model.LocalAiWizardState
import io.writeopia.resources.WrStrings
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.theme.WriteopiaTheme
import io.writeopia.theme.v4.WrV4
import io.writeopia.theme.v4.WrV4Theme
import io.writeopia.ui.LocalAiWizardDialog

const val V4_SETUP_AI_CONTINUE_TAG = "v4.setup.ai.continue"
const val V4_SETUP_AI_SKIP_TAG = "v4.setup.ai.skip"
const val V4_SETUP_AI_CONFIGURE_TAG = "v4.setup.ai.configure"
const val V4_SETUP_FOLDER_CHOOSE_TAG = "v4.setup.folder.choose"
const val V4_SETUP_FOLDER_CONTINUE_TAG = "v4.setup.folder.continue"

/** 560 dp, `size/dialog-md`: the Mac's width for the two setup steps. */
private val SETUP_WIDTH = 560.dp

/**
 * "Set up AI", the first setup step of the private space on desktop, after the Mac app: which AI
 * answers in the editor. The desktop app has one, the local AI (Ollama or llmman), shown as a card
 * with its status, "Configure…" (the wizard that finds the server and downloads a model) and the
 * download while it runs; the manual configuration is folded under it.
 *
 * Continue goes on when the local AI is ready or downloading, and opens the wizard otherwise; only
 * "Skip, set up later" leaves the step without a working AI. A model picked in the wizard starts
 * downloading in the background (an AI task) and the step goes on by itself.
 */
@Composable
fun LocalAiSetupV4Screen(
    darkTheme: Boolean,
    controller: LocalAiConfigController,
    onContinue: () -> Unit,
    navigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val models by controller.modelsForUrl.collectAsState()
    val selectedModel by controller.localAiSelectedModelState.collectAsState()
    val download by controller.downloadModelState.collectAsState()
    val wizard by controller.wizardState.collectAsState()

    val isDetecting = wizard is LocalAiWizardState.DetectingProviders
    val isDownloading = download is ResultData.InProgress || download is ResultData.Loading
    val isConfigured = selectedModel.isNotBlank() &&
        (models as? ResultData.Complete)?.data?.contains(selectedModel) == true

    LaunchedEffect(Unit) {
        // Whether the local AI is ready is only known once its models are read.
        if (models is ResultData.Idle) controller.retryModels()
    }

    WrV4Theme(darkTheme = darkTheme) {
        WrV4OnboardingScreen(
            modifier = modifier,
            back = navigateBack,
            backDescription = WrStrings.v4Back(),
            backLabel = WrStrings.v4ChooseSpace(),
            width = SETUP_WIDTH,
            content = {
                WrV4TitleBlock(
                    eyebrow = WrStrings.v4PrivateStep1(),
                    title = WrStrings.v4SetUpAi(),
                    subtitle = WrStrings.v4SetUpAiSubtitle(),
                )
                Spacer(Modifier.size(WrV4.space.s300))
                Column(verticalArrangement = Arrangement.spacedBy(WrV4.space.s150)) {
                    LocalAiCard(
                        status = when {
                            isDetecting -> WrStrings.v4StatusDetecting() to WrV4PillKind.INFO
                            isDownloading -> WrStrings.v4StatusDownloading() to WrV4PillKind.INFO
                            isConfigured -> WrStrings.v4StatusReady() to WrV4PillKind.SUCCESS
                            else -> WrStrings.v4StatusNotConfigured() to WrV4PillKind.NEUTRAL
                        },
                        meta = when {
                            isDetecting -> WrStrings.v4LookingForLocalAi()
                            isConfigured -> selectedModel
                            else -> null
                        },
                        configureEnabled = !isDetecting && !isDownloading,
                        onConfigure = controller::openWizard,
                    )

                    DownloadProgress(download)

                    ManualConfiguration(darkTheme, controller)
                }
            },
            footer = {
                WrV4Button(
                    text = WrStrings.v4Continue(),
                    onClick = {
                        if (isConfigured || isDownloading) onContinue() else controller.openWizard()
                    },
                    kind = WrV4ButtonKind.PRIMARY,
                    fillsWidth = true,
                    // While the models are read, whether the local AI is ready isn't known yet.
                    enabled = !isDetecting && models !is ResultData.Loading,
                    modifier = Modifier.testTag(V4_SETUP_AI_CONTINUE_TAG)
                )
                // Goes on without configuring anything: the AI can be set up later in Settings.
                WrV4Button(
                    text = WrStrings.v4SkipSetUpLater(),
                    onClick = {
                        controller.closeWizard()
                        onContinue()
                    },
                    kind = WrV4ButtonKind.GHOST,
                    fillsWidth = true,
                    modifier = Modifier.testTag(V4_SETUP_AI_SKIP_TAG)
                )
            },
        )
    }

    // The wizard is the one of Settings, on the app's earlier look.
    WriteopiaTheme(darkTheme = darkTheme) {
        LocalAiWizardDialog(
            wizardState = controller.wizardState,
            onClose = controller::closeWizard,
            onSelectProviderAndModel = { providerUrl, modelName ->
                controller.selectProviderAndModel(providerUrl, modelName, onContinue)
            },
            onRetry = controller::openWizard
        )
    }
}

/** The local AI, `v4/OptionCard` with its status and "Configure…". */
@Composable
private fun LocalAiCard(
    status: Pair<String, WrV4PillKind>,
    meta: String?,
    configureEnabled: Boolean,
    onConfigure: () -> Unit,
) {
    val colors = WrV4.colors
    val shape = RoundedCornerShape(WrV4.radius.lg)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bgRaised, shape)
            .border(1.dp, colors.borderDefault, shape)
            .padding(WrV4.space.s200),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(WrV4.space.s150)
    ) {
        WrV4IconTile(icon = WrIcons.ai, accent = true)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(WrV4.space.s50)
        ) {
            Text(WrStrings.v4LocalAi(), style = WrV4.type.headingSmall, color = colors.textPrimary)
            Text(WrStrings.v4LocalAiDescription(), style = WrV4.type.bodySmall, color = colors.textSecondary)
            Row(
                modifier = Modifier.padding(top = WrV4.space.s50),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(WrV4.space.s100)
            ) {
                WrV4Pill(status.first, status.second)
                if (meta != null) {
                    Text(
                        meta,
                        style = WrV4.type.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = colors.textTertiary,
                        maxLines = 1
                    )
                }
            }
        }
        WrV4Button(
            text = WrStrings.v4Configure(),
            onClick = onConfigure,
            kind = WrV4ButtonKind.SECONDARY,
            size = WrV4ButtonSize.MEDIUM,
            // One download at a time: the wizard would start a second one.
            enabled = configureEnabled,
            modifier = Modifier.testTag(V4_SETUP_AI_CONFIGURE_TAG)
        )
    }
}

/** A model downloading from the manual configuration, with its progress. */
@Composable
private fun DownloadProgress(download: ResultData<DownloadState>) {
    val colors = WrV4.colors
    when (download) {
        is ResultData.Loading -> WrV4StatusBanner(WrStrings.v4StatusDownloading())
        is ResultData.InProgress -> {
            val progress = download.data
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.bgSubtle, RoundedCornerShape(WrV4.radius.lg))
                    .padding(WrV4.space.s200),
                verticalArrangement = Arrangement.spacedBy(WrV4.space.s100)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        progress.title,
                        style = WrV4.type.labelMedium,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Text(progress.info, style = WrV4.type.bodySmall, color = colors.textTertiary)
                }
                WrV4ProgressBar(value = progress.percentage)
                Text(WrStrings.v4DownloadContinues(), style = WrV4.type.bodySmall, color = colors.textTertiary)
            }
        }
        is ResultData.Error -> WrV4ErrorText("${WrStrings.errorModelDownload()} ${download.exception?.message.orEmpty()}")
        is ResultData.Complete, is ResultData.Idle -> Unit
    }
}

/** "Manual configuration", folded: the URL, the installed models and a model to download. */
@Composable
private fun ManualConfiguration(darkTheme: Boolean, controller: LocalAiConfigController) {
    var expanded by remember { mutableStateOf(false) }
    val colors = WrV4.colors

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = WrV4.size.controlLg)
                .clip(RoundedCornerShape(WrV4.radius.md))
                .clickable(role = Role.Button) { expanded = !expanded }
                .pointerHoverIcon(PointerIcon.Hand)
                .padding(horizontal = WrV4.space.s50),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                WrStrings.v4ManualConfiguration(),
                style = WrV4.type.labelMedium,
                color = colors.textSecondary,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = if (expanded) WrIcons.smallArrowUp else WrIcons.smallArrowDown,
                contentDescription = null,
                tint = colors.iconSecondary,
                modifier = Modifier.size(16.dp)
            )
        }

        AnimatedVisibility(visible = expanded) {
            // The fields of Settings, on the app's earlier look.
            WriteopiaTheme(darkTheme = darkTheme) {
                LocalAiManualConfiguration(controller, modifier = Modifier.padding(top = WrV4.space.s150))
            }
        }
    }
}

/**
 * "Choose a local folder", the second setup step of the private space on desktop, after the Mac
 * app: the folder of the computer that keeps a copy of the workspace as files. The whole field
 * chooses it, with the path and "Choose…" at its end. It can be skipped: with no folder, the
 * documents stay in the app.
 */
@Composable
fun LocalFolderSetupV4Screen(
    darkTheme: Boolean,
    folderPath: String,
    chooseFolder: () -> Unit,
    onContinue: () -> Unit,
    navigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    WrV4Theme(darkTheme = darkTheme) {
        val colors = WrV4.colors
        val shape = RoundedCornerShape(WrV4.radius.md)

        WrV4OnboardingScreen(
            modifier = modifier,
            back = navigateBack,
            backDescription = WrStrings.v4Back(),
            width = SETUP_WIDTH,
            content = {
                WrV4TitleBlock(
                    eyebrow = WrStrings.v4PrivateStep2(),
                    title = WrStrings.v4ChooseLocalFolder(),
                    subtitle = WrStrings.v4ChooseLocalFolderSubtitle(),
                )
                Spacer(Modifier.size(WrV4.space.s300))
                Column(verticalArrangement = Arrangement.spacedBy(WrV4.space.s100)) {
                    Text(WrStrings.v4Folder(), style = WrV4.type.labelSmall, color = colors.textSecondary)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = WrV4.size.controlLg)
                            .clip(shape)
                            .background(colors.bgHover, shape)
                            .clickable(role = Role.Button, onClick = chooseFolder)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .padding(horizontal = WrV4.space.s150, vertical = WrV4.space.s100)
                            .testTag(V4_SETUP_FOLDER_CHOOSE_TAG),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(WrV4.space.s100)
                    ) {
                        Icon(
                            imageVector = WrIcons.folder,
                            contentDescription = null,
                            tint = colors.iconSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = folderPath.ifBlank { WrStrings.v4NoFolderChosen() },
                            style = WrV4.type.bodyMedium,
                            color = if (folderPath.isBlank()) colors.textTertiary else colors.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(WrStrings.v4ChooseFolder(), style = WrV4.type.labelMedium, color = colors.accent)
                    }
                    if (folderPath.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(WrV4.space.s100)
                        ) {
                            Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = WrIcons.check,
                                    contentDescription = null,
                                    tint = colors.success,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            Text(WrStrings.v4ReadyToUse(), style = WrV4.type.bodySmall, color = colors.textTertiary)
                        }
                    }
                }
            },
            footer = {
                WrV4Button(
                    text = WrStrings.v4StartWriting(),
                    onClick = onContinue,
                    kind = WrV4ButtonKind.PRIMARY,
                    fillsWidth = true,
                    modifier = Modifier.testTag(V4_SETUP_FOLDER_CONTINUE_TAG)
                )
            },
        )
    }
}
