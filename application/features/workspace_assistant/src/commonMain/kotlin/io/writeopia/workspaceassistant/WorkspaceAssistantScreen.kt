package io.writeopia.workspaceassistant

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.writeopia.app.dto.ai.FolderTemplate
import io.writeopia.app.dto.ai.WorkspaceStructure
import io.writeopia.common.utils.configuration.LocalPlatform
import io.writeopia.common.utils.configuration.PlatformType
import io.writeopia.common.utils.icons.WrIcons
import io.writeopia.designsystem.WrRadii
import io.writeopia.designsystem.WrSizes
import io.writeopia.designsystem.WrSpacing
import io.writeopia.designsystem.WrTypography
import io.writeopia.designsystem.buttons.WrBackButton
import io.writeopia.designsystem.buttons.WrBackLink
import io.writeopia.designsystem.buttons.WrButton
import io.writeopia.designsystem.buttons.WrButtonKind
import io.writeopia.designsystem.cards.WrCard
import io.writeopia.designsystem.feedback.WrErrorText
import io.writeopia.designsystem.forms.WrField
import io.writeopia.designsystem.forms.WrTextField
import io.writeopia.resources.WrStrings
import io.writeopia.theme.WriteopiaTheme
import kotlinx.coroutines.delay

private const val TYPING_MS_PER_CHARACTER = 18L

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
        AssistantHeader()

        when (val current = state) {
            WorkspaceAssistantUiState.Loading -> ThinkingDots()

            WorkspaceAssistantUiState.Welcome -> Welcome(
                onCreate = { viewModel.start(firstQuestion) },
                onSkip = viewModel::skip,
            )

            is WorkspaceAssistantUiState.Asking -> Asking(current, onAnswer = viewModel::answer)

            WorkspaceAssistantUiState.Thinking -> ThinkingDots()

            WorkspaceAssistantUiState.Failed -> Failed(onRetry = viewModel::retry, onSkip = viewModel::skip)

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
private fun AssistantFrame(
    modifier: Modifier,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = WriteopiaTheme.palette

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val compact = maxWidth < 600.dp
        val body: @Composable ColumnScope.() -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s300), content = content)
        }

        if (compact) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.bgRaised)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = WrSpacing.s200 + WrSpacing.s50, vertical = WrSpacing.s300)
            ) {
                CloseButton(onClose, Modifier.padding(bottom = WrSpacing.s200))
                body()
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
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = windowHeight)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(WrSpacing.s300)
                ) {
                    CloseButton(onClose, Modifier.align(Alignment.TopStart))
                    WrCard(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(vertical = WrSpacing.s600)
                            .widthIn(max = 560.dp),
                        content = body
                    )
                }
            }
        }
    }
}

@Composable
private fun CloseButton(onClose: () -> Unit, modifier: Modifier) {
    if (LocalPlatform.current == PlatformType.DESKTOP) {
        WrBackLink(WrStrings.obBack(), onClose, modifier = modifier)
    } else {
        WrBackButton(WrStrings.obBack(), onClose, modifier = modifier)
    }
}

@Composable
private fun AssistantHeader() {
    val colors = WriteopiaTheme.palette
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WrSpacing.s150)) {
        Box(
            modifier = Modifier.size(WrSizes.controlMd).background(colors.aiSubtle, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(WrIcons.ai, contentDescription = null, tint = colors.ai, modifier = Modifier.size(WrSizes.iconSm))
        }
        Text(WrStrings.waEyebrow(), style = WrTypography.overline, color = colors.ai)
    }
}

/**
 * [text] written out a character at a time, like someone typing; [onDone] once it is all there.
 * Screen readers get the whole text at once.
 */
@Composable
private fun TypedText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    onDone: () -> Unit = {},
) {
    var shown by remember(text) { mutableIntStateOf(0) }

    LaunchedEffect(text) {
        while (shown < text.length) {
            delay(TYPING_MS_PER_CHARACTER)
            shown++
        }
        onDone()
    }

    // Read once, whole, by screen readers: neither copy below is read on its own.
    Box(modifier = modifier.clearAndSetSemantics { this.text = AnnotatedString(text) }) {
        // The whole text, invisible, holds the final height so nothing below jumps as it types.
        Text(text, style = style, modifier = Modifier.alpha(0f))
        Text(text.take(shown), style = style, color = WriteopiaTheme.palette.textPrimary)
    }
}

@Composable
private fun Revealed(visible: Boolean, content: @Composable ColumnScope.() -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 6 },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s150), content = content)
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
private fun Asking(state: WorkspaceAssistantUiState.Asking, onAnswer: (String) -> Unit) {
    val question = state.question
    var typed by remember(question) { mutableStateOf(false) }
    var describing by rememberSaveable(question.text) { mutableStateOf(false) }
    var description by rememberSaveable(question.text) { mutableStateOf("") }

    TypedText(question.text, WrTypography.headingMedium, onDone = { typed = true })

    Revealed(typed) {
        question.options.forEachIndexed { index, option ->
            AnswerOption(
                text = option,
                selected = false,
                onClick = { onAnswer(option) },
                modifier = Modifier.testTag("WorkspaceAssistant.option.$index")
            )
        }

        AnswerOption(
            text = WrStrings.waOptionDescribe(),
            selected = describing,
            leading = WrIcons.edit,
            onClick = { describing = true },
            modifier = Modifier.testTag("WorkspaceAssistant.describe")
        )

        if (describing) {
            DescriptionField(
                value = description,
                onValueChange = { description = it.take(WorkspaceAssistantViewModel.MAX_ANSWER_LENGTH) },
            )
            WrButton(
                text = WrStrings.waSend(),
                onClick = { onAnswer(description) },
                kind = WrButtonKind.PRIMARY,
                enabled = description.isNotBlank(),
                fillsWidth = true,
                modifier = Modifier.testTag("WorkspaceAssistant.send")
            )
        }
    }
}

/** One answer to pick: a bordered row, the accent when hovered or chosen. */
@Composable
private fun AnswerOption(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
    val colors = WriteopiaTheme.palette
    val shape = RoundedCornerShape(WrRadii.lg)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val border by animateColorAsState(
        when {
            selected -> colors.accent
            hovered -> colors.borderStrong
            else -> colors.borderDefault
        },
        tween(150)
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = WrSizes.touchTarget)
            .clip(shape)
            .background(if (selected) colors.accentSubtle else colors.bgRaised, shape)
            .border(if (selected) 1.5.dp else 1.dp, border, shape)
            .hoverable(interaction)
            .clickable(
                interactionSource = interaction,
                indication = androidx.compose.material3.ripple(),
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = WrSpacing.s200, vertical = WrSpacing.s150),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WrSpacing.s150)
    ) {
        if (leading != null) {
            Icon(leading, contentDescription = null, tint = colors.iconSecondary, modifier = Modifier.size(WrSizes.iconSm))
        }
        Text(text, style = WrTypography.labelLarge, color = colors.textPrimary, modifier = Modifier.weight(1f))
        Icon(
            WrIcons.smallArrowRight,
            contentDescription = null,
            tint = colors.iconTertiary,
            modifier = Modifier.size(WrSizes.iconSm)
        )
    }
}

/** The free-text answer: three lines tall, growing with the text. */
@Composable
private fun DescriptionField(value: String, onValueChange: (String) -> Unit) {
    val colors = WriteopiaTheme.palette
    val shape = RoundedCornerShape(WrRadii.md)
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusRequester = remember { FocusRequester() }
    val placeholder = WrStrings.waDescribePlaceholder()

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        textStyle = WrTypography.bodyLarge.copy(color = colors.textPrimary),
        cursorBrush = SolidColor(colors.accent),
        interactionSource = interaction,
        minLines = 3,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Default),
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .semantics { contentDescription = placeholder }
            .testTag("WorkspaceAssistant.description"),
        decorationBox = { inner ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.bgRaised, shape)
                    .border(if (focused) 1.5.dp else 1.dp, if (focused) colors.accent else colors.borderDefault, shape)
                    .padding(WrSpacing.s150)
            ) {
                if (value.isEmpty()) {
                    Text(placeholder, style = WrTypography.bodyLarge, color = colors.textTertiary)
                }
                inner()
            }
        }
    )
}

/** Three dots rising in turn while the AI decides what comes next. */
@Composable
private fun ThinkingDots() {
    val colors = WriteopiaTheme.palette
    val transition = rememberInfiniteTransition()
    val label = WrStrings.waThinking()

    Row(
        modifier = Modifier.semantics { contentDescription = label }.testTag("WorkspaceAssistant.thinking"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(WrSpacing.s100)
    ) {
        repeat(3) { index ->
            val alpha by transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 500, delayMillis = index * 160),
                    repeatMode = RepeatMode.Reverse
                )
            )
            Box(Modifier.size(8.dp).alpha(alpha).background(colors.ai, CircleShape))
        }
        Spacer(Modifier.size(WrSpacing.s50))
        Text(label, style = WrTypography.bodySmall, color = colors.textTertiary)
    }
}

@Composable
private fun Failed(onRetry: () -> Unit, onSkip: () -> Unit) {
    WrErrorText(WrStrings.waError())
    Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s100)) {
        WrButton(WrStrings.obTryAgain(), onClick = onRetry, kind = WrButtonKind.PRIMARY, fillsWidth = true)
        WrButton(WrStrings.waSkip(), onClick = onSkip, kind = WrButtonKind.GHOST, fillsWidth = true)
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
