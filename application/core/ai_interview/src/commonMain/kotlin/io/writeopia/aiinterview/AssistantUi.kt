package io.writeopia.aiinterview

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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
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
import io.writeopia.resources.WrStrings
import io.writeopia.theme.WriteopiaTheme
import kotlinx.coroutines.delay

private const val TYPING_MS_PER_CHARACTER = 18L

/**
 * The frame of an assistant: a card in the middle of the window on a large screen, the whole
 * screen on a phone or tablet (never a card there), with a back button that calls [onClose].
 * With [fillHeight] the content takes the whole height instead of scrolling, so a child given
 * `Modifier.weight(1f)` grows to fill it (the presentation brief).
 */
@Composable
fun AssistantFrame(
    modifier: Modifier,
    onClose: () -> Unit,
    fillHeight: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = WriteopiaTheme.palette
    val isMobile = LocalPlatform.current.isMobile()

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val compact = isMobile || maxWidth < 600.dp
        val body: @Composable ColumnScope.() -> Unit = {
            Column(
                modifier = if (fillHeight) Modifier.weight(1f) else Modifier,
                verticalArrangement = Arrangement.spacedBy(WrSpacing.s300),
                content = content
            )
        }

        if (compact) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.bgRaised)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .imePadding()
                    .then(if (fillHeight) Modifier else Modifier.verticalScroll(rememberScrollState()))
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
                    .then(if (fillHeight) Modifier else Modifier.verticalScroll(rememberScrollState()))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (fillHeight) Modifier.fillMaxSize() else Modifier.heightIn(min = windowHeight))
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(WrSpacing.s300)
                ) {
                    CloseButton(onClose, Modifier.align(Alignment.TopStart))
                    WrCard(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(vertical = WrSpacing.s600)
                            .widthIn(max = 560.dp)
                            .then(if (fillHeight) Modifier.fillMaxHeight() else Modifier),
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

/** The AI mark and [eyebrow] above the assistant's words, and [trailing] at the end of the row. */
@Composable
fun AssistantHeader(eyebrow: String, trailing: @Composable () -> Unit = {}) {
    val colors = WriteopiaTheme.palette
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WrSpacing.s150)) {
        Box(
            modifier = Modifier.size(WrSizes.controlMd).background(colors.aiSubtle, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(WrIcons.ai, contentDescription = null, tint = colors.ai, modifier = Modifier.size(WrSizes.iconSm))
        }
        Text(eyebrow, style = WrTypography.overline, color = colors.ai, modifier = Modifier.weight(1f))
        trailing()
    }
}

/**
 * [text] written out a character at a time, like someone typing; [onDone] once it is all there.
 * Screen readers get the whole text at once.
 */
@Composable
fun TypedText(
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

/** [content] faded and slid in once [visible]. */
@Composable
fun Revealed(
    visible: Boolean,
    modifier: Modifier = Modifier,
    /** Its column takes the whole space [modifier] gives it, for a child with a weight. */
    fill: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 6 },
    ) {
        Column(
            modifier = if (fill) Modifier.fillMaxSize() else Modifier,
            verticalArrangement = Arrangement.spacedBy(WrSpacing.s150),
            content = content
        )
    }
}

/**
 * A question of an interview, typed out, then its options and the free-text option ("I would like
 * to describe it"), which opens a text box with Send. A question without options shows the text
 * box at once. Test tags start with [tagPrefix].
 */
@Composable
fun InterviewAsking(
    question: InterviewQuestion,
    onAnswer: (String) -> Unit,
    tagPrefix: String,
    placeholder: String = WrStrings.waDescribePlaceholder(),
    /**
     * Why the text can't be sent, null when it can. Without it the text box takes at most
     * [InterviewFlow.MAX_ANSWER_LENGTH] characters.
     */
    refusal: (@Composable (String) -> String?)? = null,
) {
    val freeTextOnly = question.options.isEmpty()
    var typed by remember(question) { mutableStateOf(false) }
    var describing by rememberSaveable(question.text) { mutableStateOf(freeTextOnly) }
    var description by rememberSaveable(question.text) { mutableStateOf("") }

    TypedText(question.text, WrTypography.headingMedium, onDone = { typed = true })

    Revealed(typed) {
        question.options.forEachIndexed { index, option ->
            AnswerOption(
                text = option,
                selected = false,
                onClick = { onAnswer(option) },
                modifier = Modifier.testTag("$tagPrefix.option.$index")
            )
        }

        if (!freeTextOnly) {
            AnswerOption(
                text = WrStrings.waOptionDescribe(),
                selected = describing,
                leading = WrIcons.edit,
                onClick = { describing = true },
                modifier = Modifier.testTag("$tagPrefix.describe")
            )
        }

        if (describing) {
            val refused = refusal?.invoke(description)
            DescriptionField(
                value = description,
                onValueChange = { description = if (refusal == null) it.take(InterviewFlow.MAX_ANSWER_LENGTH) else it },
                placeholder = placeholder,
                minLines = if (freeTextOnly) 5 else 3,
                modifier = Modifier.testTag("$tagPrefix.description"),
            )
            if (refused != null) WrErrorText(refused)
            WrButton(
                text = WrStrings.waSend(),
                onClick = { onAnswer(description) },
                kind = WrButtonKind.PRIMARY,
                enabled = description.isNotBlank() && refused == null,
                fillsWidth = true,
                modifier = Modifier.testTag("$tagPrefix.send")
            )
        }
    }
}

/** One answer to pick: a bordered row, the accent when hovered or chosen. */
@Composable
fun AnswerOption(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: ImageVector? = null,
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
                indication = ripple(),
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

/** A free-text answer: [minLines] tall, growing with the text, focused when shown if [autoFocus]. */
@Composable
fun DescriptionField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    minLines: Int = 3,
    autoFocus: Boolean = true,
    /** Takes the whole height [modifier] gives it, scrolling inside when the text is longer. */
    fillHeight: Boolean = false,
) {
    val colors = WriteopiaTheme.palette
    val shape = RoundedCornerShape(WrRadii.md)
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) { if (autoFocus) focusRequester.requestFocus() }

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        textStyle = WrTypography.bodyLarge.copy(color = colors.textPrimary),
        cursorBrush = SolidColor(colors.accent),
        interactionSource = interaction,
        minLines = minLines,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Default),
        modifier = modifier
            .fillMaxWidth()
            .then(if (fillHeight) Modifier.fillMaxHeight() else Modifier)
            .focusRequester(focusRequester)
            .semantics { contentDescription = placeholder },
        decorationBox = { inner ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (fillHeight) Modifier.fillMaxHeight() else Modifier)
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

/** Three dots rising in turn while the AI decides what comes next, with [label] beside them. */
@Composable
fun ThinkingDots(
    modifier: Modifier = Modifier,
    label: String = WrStrings.waThinking(),
) {
    val colors = WriteopiaTheme.palette
    val transition = rememberInfiniteTransition()

    Row(
        modifier = modifier.semantics { contentDescription = label },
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

/** The AI could not answer: [message], "Try again", and a way out ([secondaryText]). */
@Composable
fun InterviewFailed(
    onRetry: () -> Unit,
    secondaryText: String,
    onSecondary: () -> Unit,
    message: String = WrStrings.waError(),
) {
    WrErrorText(message)
    Column(verticalArrangement = Arrangement.spacedBy(WrSpacing.s100)) {
        WrButton(WrStrings.obTryAgain(), onClick = onRetry, kind = WrButtonKind.PRIMARY, fillsWidth = true)
        WrButton(secondaryText, onClick = onSecondary, kind = WrButtonKind.GHOST, fillsWidth = true)
    }
}
