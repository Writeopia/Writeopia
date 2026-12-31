package io.writeopia.presentationassistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import io.writeopia.aiinterview.AssistantFrame
import io.writeopia.aiinterview.AssistantHeader
import io.writeopia.aiinterview.DescriptionField
import io.writeopia.aiinterview.InterviewAsking
import io.writeopia.aiinterview.InterviewFailed
import io.writeopia.aiinterview.InterviewFlow
import io.writeopia.aiinterview.InterviewQuestion
import io.writeopia.aiinterview.Revealed
import io.writeopia.aiinterview.ThinkingDots
import io.writeopia.aiinterview.TypedText
import io.writeopia.core.presentations.api.WebPresentationsApi
import io.writeopia.designsystem.WrSpacing
import io.writeopia.designsystem.WrTypography
import io.writeopia.designsystem.buttons.WrButton
import io.writeopia.designsystem.buttons.WrButtonKind
import io.writeopia.designsystem.feedback.WrErrorText
import io.writeopia.designsystem.feedback.WrPill
import io.writeopia.designsystem.feedback.WrPillKind
import io.writeopia.designsystem.forms.WrField
import io.writeopia.designsystem.forms.WrTextField
import io.writeopia.localpresentations.LocalAiStatus
import io.writeopia.resources.WrStrings
import io.writeopia.theme.WriteopiaTheme
import kotlinx.coroutines.launch

private const val TAG = "PresentationAssistant"

/**
 * The presentation assistant of the "+" menu: built like the workspace assistant (a card in the
 * middle of the window on a large screen, the whole screen on a phone). The person explains the
 * presentation, answers the AI's questions, checks the brief and creates it; the page opens in the
 * browser once made. [onClose] leaves (the interview is dropped); while the presentation is
 * being made it is "Do in background": the job goes on and its notification tells when it's done.
 */
@Composable
fun PresentationAssistantScreen(
    viewModel: PresentationAssistantViewModel,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsState()
    val aiChoice by viewModel.aiChoice.collectAsState()
    val isLocal = aiChoice?.selected == PresentationAi.LOCAL
    val drafts = rememberSaveableStateHolder()
    val firstQuestion = InterviewQuestion(text = WrStrings.paFirstQuestion(), options = emptyList())

    LaunchedEffect(Unit) { viewModel.start(firstQuestion) }

    // The brief takes the whole height, so a long one reads without scrolling the screen.
    AssistantFrame(modifier = modifier, onClose = onClose, fillHeight = state is PresentationAssistantUiState.Ready) {
        AssistantHeader(WrStrings.paEyebrow())
        val isFirstQuestion = (state as? PresentationAssistantUiState.Asking)?.number == 1
        aiChoice?.let { choice -> AiChoice(choice, canChange = isFirstQuestion, onSelect = viewModel::selectAi) }
        aiChoice?.otherComputer?.let { computer ->
            Text(
                WrStrings.paLocalOtherComputer(computer),
                style = WrTypography.bodyMedium,
                color = WriteopiaTheme.palette.textSecondary,
                modifier = Modifier.testTag("$TAG.otherComputer"),
            )
        }

        when (val current = state) {
            PresentationAssistantUiState.Idle,
            PresentationAssistantUiState.Thinking -> ThinkingDots(Modifier.testTag("$TAG.thinking"))

            is PresentationAssistantUiState.Asking -> if (aiChoice?.needsSetup == true) {
                val refused = aiChoice?.localAi as? LocalAiStatus.Refused
                Text(
                    if (refused != null) WrStrings.paLocalRefused(refused.computer) else WrStrings.paLocalSetup(),
                    style = WrTypography.bodyLarge,
                    color = WriteopiaTheme.palette.textPrimary,
                    modifier = Modifier.testTag("$TAG.setup"),
                )
            } else {
                // Keeps what was typed while the AI is changed, until it is sent.
                val draft = "${current.number} ${current.question.text}"
                drafts.SaveableStateProvider(draft) {
                    InterviewAsking(
                        question = current.question,
                        onAnswer = { answer ->
                            drafts.removeState(draft)
                            viewModel.answer(answer)
                        },
                        tagPrefix = TAG,
                        placeholder = if (current.number == 1) WrStrings.paDescribePlaceholder() else WrStrings.waDescribePlaceholder(),
                        // The local AI takes a whole text to present, and says when one is too long for it.
                        maxLength = if (isLocal) Int.MAX_VALUE else InterviewFlow.MAX_ANSWER_LENGTH,
                        isTooLong = viewModel::isTooLong,
                        tooLongMessage = WrStrings.paTooLong(),
                    )
                }
            }

            is PresentationAssistantUiState.Failed -> InterviewFailed(
                onRetry = viewModel::retry,
                secondaryText = WrStrings.paStartOver(),
                onSecondary = { viewModel.startOver(firstQuestion) },
                message = current.message ?: WrStrings.waError(),
            )

            is PresentationAssistantUiState.Ready -> Ready(
                brief = current.brief,
                onCreate = viewModel::create,
                onStartOver = { viewModel.startOver(firstQuestion) },
            )

            is PresentationAssistantUiState.Generating -> Generating(current.stage, onInBackground = onClose)

            is PresentationAssistantUiState.GenerationFailed -> {
                WrErrorText(current.message ?: WrStrings.waError())
                Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s100)) {
                    WrButton(
                        WrStrings.obTryAgain(),
                        onClick = { viewModel.create(current.brief.title, current.brief.brief) },
                        kind = WrButtonKind.PRIMARY,
                        fillsWidth = true,
                        modifier = Modifier.testTag("$TAG.retryCreate"),
                    )
                    WrButton(
                        WrStrings.paStartOver(),
                        onClick = { viewModel.startOver(firstQuestion) },
                        kind = WrButtonKind.GHOST,
                        fillsWidth = true,
                    )
                }
            }

            is PresentationAssistantUiState.Done -> Done(current.presentation, viewModel::linkOf, onClose)
        }
    }
}

/** The AI that makes the presentation: to choose while nothing was answered, then only said. */
@Composable
private fun AiChoice(choice: PresentationAiChoice, canChange: Boolean, onSelect: (PresentationAi) -> Unit) {
    val shown = if (canChange) choice.options else listOf(choice.selected)
    Row(
        modifier = Modifier.testTag("$TAG.ai").then(if (shown.size > 1) Modifier.selectableGroup() else Modifier),
        horizontalArrangement = Arrangement.spacedBy(WrSpacing.s100),
    ) {
        shown.forEach { ai ->
            val name = if (ai == PresentationAi.CLOUD) WrStrings.paAiCloud() else WrStrings.paAiLocal()
            val isSelected = ai == choice.selected
            WrPill(
                text = name,
                kind = if (isSelected) WrPillKind.AI else WrPillKind.NEUTRAL,
                showsDot = isSelected,
                modifier = if (shown.size == 1) {
                    Modifier
                } else {
                    Modifier.testTag("$TAG.ai.${ai.name.lowercase()}")
                        .clip(CircleShape)
                        .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(ai) })
                },
            )
        }
    }
}

@Composable
private fun ColumnScope.Ready(
    brief: PresentationBrief,
    onCreate: (String, String) -> Unit,
    onStartOver: () -> Unit,
) {
    val colors = WriteopiaTheme.palette
    var typed by remember { mutableStateOf(false) }
    var title by rememberSaveable(brief) { mutableStateOf(brief.title) }
    var text by rememberSaveable(brief) { mutableStateOf(brief.brief) }
    var invalid by remember { mutableStateOf(false) }

    fun create() {
        if (PresentationAssistantViewModel.isValid(title, text)) {
            invalid = false
            onCreate(title, text)
        } else {
            invalid = true
        }
    }

    TypedText(WrStrings.paBriefTitle(), WrTypography.headingLarge, onDone = { typed = true })

    Revealed(typed, modifier = Modifier.weight(1f), fill = true) {
        Text(WrStrings.paBriefHint(), style = WrTypography.bodyMedium, color = colors.textSecondary)

        WrField(label = WrStrings.paTitle()) {
            WrTextField(
                value = title,
                onValueChange = {
                    title = PresentationAssistantViewModel.limited(it, PresentationAssistantViewModel.MAX_TITLE_LENGTH)
                    invalid = false
                },
                isError = invalid && title.isBlank(),
                imeAction = ImeAction.Next,
                modifier = Modifier.testTag("$TAG.title")
            )
        }
        // Grows to every bit of height left, scrolling inside when the brief is longer.
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(WrSpacing.s100)) {
            Text(WrStrings.paBrief(), style = WrTypography.labelLarge, color = colors.textSecondary)
            DescriptionField(
                value = text,
                onValueChange = {
                    text = PresentationAssistantViewModel.limited(it, PresentationAssistantViewModel.MAX_BRIEF_LENGTH)
                    invalid = false
                },
                placeholder = WrStrings.paBrief(),
                minLines = 4,
                autoFocus = false,
                fillHeight = true,
                modifier = Modifier.weight(1f).testTag("$TAG.brief"),
            )
        }
        if (invalid) WrErrorText(WrStrings.paTitleRules())

        WrButton(
            text = WrStrings.paCreate(),
            onClick = ::create,
            kind = WrButtonKind.PRIMARY,
            fillsWidth = true,
            modifier = Modifier.testTag("$TAG.create")
        )
        WrButton(
            text = WrStrings.paStartOver(),
            onClick = onStartOver,
            kind = WrButtonKind.GHOST,
            fillsWidth = true,
            modifier = Modifier.testTag("$TAG.startOver")
        )
    }
}

@Composable
private fun Generating(stage: String?, onInBackground: () -> Unit) {
    Text(WrStrings.paGenerating(), style = WrTypography.headingMedium, color = WriteopiaTheme.palette.textPrimary)
    ThinkingDots(
        modifier = Modifier.testTag("$TAG.generating"),
        label = WebPresentationsApi.stageText(stage.orEmpty()),
    )
    // The job is followed apart from this screen (PresentationJobFollower): leaving keeps it going.
    Text(WrStrings.paInBackgroundHint(), style = WrTypography.bodyMedium, color = WriteopiaTheme.palette.textSecondary)
    WrButton(
        text = WrStrings.paInBackground(),
        onClick = onInBackground,
        kind = WrButtonKind.SECONDARY,
        fillsWidth = true,
        modifier = Modifier.testTag("$TAG.inBackground")
    )
}

@Composable
private fun Done(
    presentation: MadePresentation,
    linkOf: suspend (MadePresentation) -> String?,
    onClose: () -> Unit,
) {
    val colors = WriteopiaTheme.palette
    val uriHandler = LocalUriHandler.current

    val coroutineScope = rememberCoroutineScope()
    var failed by remember(presentation) { mutableStateOf(false) }
    // A private presentation opens with a temporary link, asked each time.
    val open: suspend () -> Unit = {
        val link = linkOf(presentation)
        failed = link == null || runCatching { uriHandler.openUri(link) }.isFailure
    }

    // Opened once, like the editor's Presentation button; the button opens it again.
    LaunchedEffect(presentation.id) { if (!presentation.isLocal) open() }

    TypedText(
        if (presentation.isLocal) WrStrings.paLocalDoneTitle() else WrStrings.paDoneTitle(),
        WrTypography.headingLarge
    )
    Text(presentation.title, style = WrTypography.labelLarge, color = colors.textPrimary)
    Text(
        text = when {
            failed -> "The presentation could not be opened. Please try again."
            presentation.isLocal -> WrStrings.paLocalDone()
            presentation.url.isBlank() -> "Only the members of the workspace can open it, until you publish it from the documents menu."
            else -> presentation.url
        },
        style = WrTypography.bodySmall,
        color = colors.textSecondary,
        modifier = Modifier.testTag("$TAG.link")
    )

    Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s100)) {
        WrButton(
            WrStrings.paOpen(),
            onClick = { coroutineScope.launch { open() } },
            kind = WrButtonKind.PRIMARY,
            fillsWidth = true,
        )
        WrButton(
            WrStrings.paDone(),
            onClick = onClose,
            kind = WrButtonKind.GHOST,
            fillsWidth = true,
            modifier = Modifier.testTag("$TAG.done"),
        )
    }
}
