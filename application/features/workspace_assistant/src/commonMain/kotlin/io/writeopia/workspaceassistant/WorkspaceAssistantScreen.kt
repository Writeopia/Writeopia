package io.writeopia.workspaceassistant

import androidx.compose.foundation.background
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.writeopia.aiinterview.AssistantFrame
import io.writeopia.aiinterview.AssistantHeader
import io.writeopia.aiinterview.InterviewAsking
import io.writeopia.aiinterview.InterviewFailed
import io.writeopia.aiinterview.InterviewQuestion
import io.writeopia.aiinterview.Revealed
import io.writeopia.aiinterview.ThinkingDots
import io.writeopia.aiinterview.TypedText
import io.writeopia.app.dto.ai.FolderTemplate
import io.writeopia.app.dto.ai.WorkspaceStructure
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.WrRadii
import io.writeopia.designsystem.WrSizes
import io.writeopia.designsystem.WrSpacing
import io.writeopia.designsystem.WrTypography
import io.writeopia.designsystem.buttons.WrButton
import io.writeopia.designsystem.buttons.WrButtonKind
import io.writeopia.designsystem.feedback.WrErrorText
import io.writeopia.designsystem.forms.WrField
import io.writeopia.designsystem.forms.WrTextField
import io.writeopia.resources.WrStrings
import io.writeopia.theme.WriteopiaTheme

/**
 * The workspace assistant: an AI that writes to the person, one line at a time, to understand
 * how the new workspace will be used. A card in the middle of the window on a large screen, the
 * whole screen on a phone. [onClose] leaves and keeps the interview for later; [onExit] is called
 * once the person skipped or created the workspace.
 */
@Composable
fun WorkspaceAssistantScreen(
    viewModel: WorkspaceAssistantViewModel,
    onClose: () -> Unit,
    onExit: (WorkspaceAssistantExit) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsState()
    val exit by viewModel.exit.collectAsState()

    LaunchedEffect(exit) {
        exit?.let(onExit)
    }

    val firstQuestion = InterviewQuestion(
        text = WrStrings.waFirstQuestion(),
        options = listOf(WrStrings.waOptionWork(), WrStrings.waOptionPersonal(), WrStrings.waOptionDiary()),
    )

    AssistantFrame(modifier = modifier, onClose = onClose) {
        AssistantHeader(WrStrings.waEyebrow())

        when (val current = state) {
            WorkspaceAssistantUiState.Loading -> ThinkingDots(Modifier.testTag("WorkspaceAssistant.thinking"))

            WorkspaceAssistantUiState.Welcome -> Welcome(
                onCreate = { viewModel.start(firstQuestion) },
                onSkip = viewModel::skip,
            )

            is WorkspaceAssistantUiState.Asking -> InterviewAsking(
                question = current.question,
                onAnswer = viewModel::answer,
                tagPrefix = "WorkspaceAssistant",
            )

            WorkspaceAssistantUiState.Thinking -> ThinkingDots(Modifier.testTag("WorkspaceAssistant.thinking"))

            WorkspaceAssistantUiState.Failed -> InterviewFailed(
                onRetry = viewModel::retry,
                secondaryText = WrStrings.waSkip(),
                onSecondary = viewModel::skip,
            )

            is WorkspaceAssistantUiState.Proposal -> Proposal(
                state = current,
                onCreate = viewModel::create,
                onRemoveFolder = viewModel::removeFolder,
                onRemoveDocument = viewModel::removeDocument,
                onStartOver = viewModel::startOver,
            )
        }
    }
}

@Composable
private fun Welcome(onCreate: () -> Unit, onSkip: () -> Unit) {
    var typed by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s150)) {
        TypedText(WrStrings.waGreeting(), WrTypography.headingLarge, onDone = { typed = true })
        Revealed(typed) {
            Text(WrStrings.waGreetingDesc(), style = WrTypography.bodyMedium, color = WriteopiaTheme.palette.textSecondary)
        }
    }

    Revealed(typed) {
        WrButton(
            text = WrStrings.waCreate(),
            onClick = onCreate,
            kind = WrButtonKind.PRIMARY,
            fillsWidth = true,
            modifier = Modifier.testTag("WorkspaceAssistant.create")
        )
        WrButton(
            text = WrStrings.waSkip(),
            onClick = onSkip,
            kind = WrButtonKind.GHOST,
            fillsWidth = true,
            modifier = Modifier.testTag("WorkspaceAssistant.skip")
        )
    }
}

@Composable
private fun Proposal(
    state: WorkspaceAssistantUiState.Proposal,
    onCreate: (String) -> Unit,
    onRemoveFolder: (List<Int>) -> Unit,
    onRemoveDocument: (List<Int>, Int) -> Unit,
    onStartOver: () -> Unit,
) {
    val colors = WriteopiaTheme.palette
    var typed by remember { mutableStateOf(false) }
    var name by rememberSaveable(state.suggestedName) { mutableStateOf(state.suggestedName) }
    var invalidName by remember { mutableStateOf(false) }

    fun create() {
        if (WorkspaceAssistantViewModel.isValidName(name)) {
            invalidName = false
            onCreate(name)
        } else {
            invalidName = true
        }
    }

    TypedText(WrStrings.waProposalTitle(), WrTypography.headingLarge, onDone = { typed = true })

    Revealed(typed) {
        Text(WrStrings.waProposalHint(), style = WrTypography.bodyMedium, color = colors.textSecondary)

        StructurePreview(
            state.structure,
            onRemoveFolder = onRemoveFolder.takeUnless { state.creating },
            onRemoveDocument = onRemoveDocument.takeUnless { state.creating },
        )

        WrField(label = WrStrings.waWorkspaceName()) {
            WrTextField(
                value = name,
                onValueChange = {
                    name = it
                    invalidName = false
                },
                isError = invalidName,
                imeAction = ImeAction.Done,
                onImeAction = ::create,
                modifier = Modifier.testTag("WorkspaceAssistant.name")
            )
        }
        if (invalidName) WrErrorText(WrStrings.waNameRules())
        if (state.createFailed) WrErrorText(WrStrings.obCouldNotCreateWorkspace())

        WrButton(
            text = WrStrings.waCreateWorkspace(),
            onClick = ::create,
            kind = WrButtonKind.PRIMARY,
            fillsWidth = true,
            isLoading = state.creating,
            modifier = Modifier.testTag("WorkspaceAssistant.createWorkspace")
        )
        WrButton(
            text = WrStrings.waStartOver(),
            onClick = onStartOver,
            kind = WrButtonKind.GHOST,
            fillsWidth = true,
            enabled = !state.creating,
        )
    }
}

/**
 * The workspace about to be made, as it will look in the side menu: the folders the AI proposed,
 * the templates inside them, and the Tutorials folder the backend adds.
 */
@Composable
private fun StructurePreview(
    structure: WorkspaceStructure,
    onRemoveFolder: ((List<Int>) -> Unit)?,
    onRemoveDocument: ((List<Int>, Int) -> Unit)?,
) {
    val colors = WriteopiaTheme.palette
    val rows = remember(structure) { previewRows(structure) }
    // Touch screens have no hover: there the trash is always shown.
    val alwaysShowRemove = LocalPlatform.current != PlatformType.DESKTOP

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bgSubtle, RoundedCornerShape(WrRadii.lg))
            .padding(vertical = WrSpacing.s100, horizontal = WrSpacing.s150)
            .testTag("WorkspaceAssistant.structure"),
    ) {
        rows.forEach { row ->
            key(row.path, row.document, row.title) {
                val document = row.document
                val onRemove = when {
                    document == null -> onRemoveFolder?.let { remove -> { remove(row.path) } }
                    else -> onRemoveDocument?.let { remove -> { remove(row.path, document) } }
                }
                PreviewRow(
                    icon = if (document == null) WrIcons.folder else WrIcons.file,
                    title = row.title,
                    depth = row.depth,
                    onRemove = onRemove,
                    removeLabel = if (document == null) WrStrings.waRemoveFolder() else WrStrings.waRemoveDocument(),
                    alwaysShowRemove = alwaysShowRemove,
                    removeTag = if (document == null) {
                        "WorkspaceAssistant.remove.${row.path.joinToString(".")}"
                    } else {
                        "WorkspaceAssistant.removeDocument.${(row.path + document).joinToString(".")}"
                    },
                )
            }
        }
        // Always made by the backend, so it can't be removed here.
        PreviewRow(
            icon = WrIcons.folder,
            title = TUTORIALS_FOLDER,
            depth = 0,
            detail = WrStrings.waTutorialsDesc(),
        )
    }
}

@Composable
private fun PreviewRow(
    icon: ImageVector,
    title: String,
    depth: Int,
    detail: String? = null,
    onRemove: (() -> Unit)? = null,
    removeLabel: String = "",
    alwaysShowRemove: Boolean = false,
    removeTag: String = "",
) {
    val colors = WriteopiaTheme.palette
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val removeInteraction = remember { MutableInteractionSource() }
    val removeFocused by removeInteraction.collectIsFocusedAsState()
    // Hidden until hovered, but always there to be reached with the keyboard: focus shows it.
    val showRemove = hovered || removeFocused || alwaysShowRemove

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(WrRadii.md))
            .background(if (hovered && onRemove != null) colors.bgHover else Color.Transparent)
            .hoverable(interactionSource)
            .heightIn(min = 32.dp)
            .padding(start = WrSpacing.s100 + WrSpacing.s300 * depth, end = WrSpacing.s50),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WrSpacing.s100)
    ) {
        Icon(icon, contentDescription = null, tint = colors.iconSecondary, modifier = Modifier.size(WrSizes.iconSm))
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(WrSpacing.s100)
        ) {
            Text(
                title,
                style = WrTypography.labelMedium,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (detail != null) {
                Text(detail, style = WrTypography.bodySmall, color = colors.textTertiary, maxLines = 1)
            }
        }
        if (onRemove != null) {
            Icon(
                WrIcons.delete,
                contentDescription = removeLabel,
                tint = colors.iconSecondary,
                modifier = Modifier
                    .alpha(if (showRemove) 1f else 0f)
                    .clip(RoundedCornerShape(WrRadii.sm))
                    .clickable(
                        interactionSource = removeInteraction,
                        indication = LocalIndication.current,
                        onClickLabel = removeLabel,
                        role = Role.Button,
                    ) { onRemove() }
                    .padding(WrSpacing.s50)
                    .size(WrSizes.iconSm)
                    .testTag(removeTag)
            )
        }
    }
}

/** The name the backend gives the folder of tutorials (WorkspaceStructureRules.TUTORIALS_FOLDER). */
private const val TUTORIALS_FOLDER = "Tutorials"

/**
 * A line of the preview. [path] locates its folder, or for a document the folder holding it (empty
 * outside any folder), [document] being then its index there; null for a folder.
 */
private data class PreviewItem(val title: String, val depth: Int, val path: List<Int>, val document: Int? = null)

/** The tree flattened in the order of a side menu: each folder, then its folders, then its documents. */
private fun previewRows(structure: WorkspaceStructure): List<PreviewItem> {
    val rows = mutableListOf<PreviewItem>()

    fun add(folder: FolderTemplate, path: List<Int>) {
        val depth = path.size - 1
        rows += PreviewItem(folder.name, depth, path = path)
        folder.folders.forEachIndexed { i, child -> add(child, path + i) }
        folder.documents.forEachIndexed { i, doc -> rows += PreviewItem(doc.title, depth + 1, path = path, document = i) }
    }

    structure.folders.forEachIndexed { i, folder -> add(folder, listOf(i)) }
    structure.documents.forEachIndexed { i, doc -> rows += PreviewItem(doc.title, 0, path = emptyList(), document = i) }
    return rows
}
