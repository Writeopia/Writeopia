package io.writeopia.ui.drawer.factory

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.writeopia.sdk.models.files.ExternalFile
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.models.user.MentionUser
import io.writeopia.sdk.models.utils.ResultData
import io.writeopia.ui.drawer.SimpleTextDrawer
import io.writeopia.ui.drawer.StoryStepDrawer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import io.writeopia.ui.drawer.content.AddButtonDrawer
import io.writeopia.ui.drawer.content.AiAnswerDrawer
import io.writeopia.ui.drawer.content.CodeBlockDrawer
import io.writeopia.ui.drawer.content.DividerDrawer
import io.writeopia.ui.drawer.content.DocumentLinkDrawer
import io.writeopia.ui.drawer.content.EquationDrawer
import io.writeopia.ui.drawer.content.ImageDrawer
import io.writeopia.ui.drawer.content.LastEmptySpace
import io.writeopia.ui.drawer.content.LinkCardDrawer
import io.writeopia.ui.drawer.content.LoadingDrawer
import io.writeopia.ui.drawer.content.SkeletonDrawer
import io.writeopia.ui.drawer.content.RowGroupDrawer
import io.writeopia.ui.drawer.content.SlashCommand
import io.writeopia.ui.drawer.content.SpaceDrawer
import io.writeopia.ui.drawer.content.TextDrawer
import io.writeopia.ui.drawer.content.checkItemDrawer
import io.writeopia.ui.drawer.content.defaultImageShape
import io.writeopia.ui.drawer.content.defaultSlashCommands
import io.writeopia.ui.drawer.content.createTypeCommands
import io.writeopia.ui.drawer.content.headerDrawer
import io.writeopia.ui.drawer.content.swipeTextDrawer
import io.writeopia.ui.drawer.content.unOrderedListItemDrawer
import io.writeopia.ui.drawer.content.SpreadsheetDrawer
import io.writeopia.ui.manager.WriteopiaStateManager
import io.writeopia.ui.model.DrawConfig
import io.writeopia.ui.model.DrawInfo
import io.writeopia.ui.model.EmptyErase
import io.writeopia.ui.spellcheck.SpellChecker
import io.writeopia.ui.utils.codeBlockStyle
import io.writeopia.ui.utils.defaultTextStyle

private const val DRAG_ICON_WIDTH = 24

object CommonDrawers {

    @Composable
    fun create(
        manager: WriteopiaStateManager,
        marginAtBottom: Dp,
        aiExplanation: String,
        editable: Boolean = true,
        onHeaderClick: () -> Unit = {},
        dragIconWidth: Dp = DRAG_ICON_WIDTH.dp,
        lineBreakByContent: Boolean,
        drawConfig: DrawConfig,
        eventListener: (KeyEvent, TextFieldValue, StoryStep, String, EmptyErase, Int, EndOfText) -> Boolean,
        isDesktop: Boolean,
        isDarkTheme: Boolean,
        fontFamily: FontFamily? = null,
        receiveExternalFile: (List<ExternalFile>, String) -> Unit = { _, _ -> },
        headerEndContent: @Composable ((StoryStep, DrawInfo, Boolean) -> Unit)? = null,
        onDocumentLinkClick: (String) -> Unit,
        linkLeadingIcon: ImageVector? = null,
        textToolbox: @Composable (Boolean) -> Unit = {},
        slashCommands: List<SlashCommand> = defaultSlashCommands + createTypeCommands(
            onTypeChange = manager::changeStoryType,
            onTagToggle = manager::toggleTagForPosition
        ),
        slashCommandsEnabled: Boolean = true,
        spellChecker: SpellChecker? = null,
        mentionUsersState: StateFlow<ResultData<List<MentionUser>>> = MutableStateFlow(ResultData.Idle()),
        onMentionSearch: (String) -> Unit = {},
        onMentionDismiss: () -> Unit = {}
    ): Map<Int, StoryStepDrawer> {
        val commonTextModifier = Modifier.padding(
            start = drawConfig.codeBlockStartPadding.dp,
            top = drawConfig.textVerticalPadding.dp,
            bottom = drawConfig.textVerticalPadding.dp,
        )

        val innerMessageDrawer: @Composable RowScope.(Modifier, EmptyErase) -> SimpleTextDrawer =
            { modifier, emptyErase ->
                messageDrawer(
                    manager = manager,
                    modifier = modifier,
                    aiExplanation = aiExplanation,
                    eventListener = eventListener,
                    lineBreakByContent = lineBreakByContent,
                    emptyErase = emptyErase,
                    enabled = editable,
                    isDarkTheme = isDarkTheme,
                    onSelectionLister = manager::toggleSelection,
                    textStyle = { defaultTextStyle(it, fontFamily) },
                    textToolbox = textToolbox,
                    slashCommands = slashCommands,
                    slashCommandsEnabled = slashCommandsEnabled,
                    spellChecker = spellChecker,
                    mentionUsersState = mentionUsersState,
                    onMentionSearch = onMentionSearch,
                    onMentionDismiss = onMentionDismiss
                )
            }

        val codeBlockDrawer = CodeBlockDrawer(
            dragIconWidth = dragIconWidth,
            config = drawConfig,
            onDragHover = manager::onDragHover,
            onSelected = manager::onSelected,
            onDragStart = manager::onDragStart,
            onDragStop = manager::onDragStop,
            moveRequest = manager::moveRequest,
            enabled = editable,
            isDesktop = isDesktop,
            receiveExternalFile = receiveExternalFile,
            messageDrawer = {
                messageDrawer(
                    manager = manager,
                    modifier = Modifier.padding(
                        horizontal = drawConfig.codeBlockHorizontalInnerPadding.dp,
                        vertical = drawConfig.codeBlockVerticalInnerPadding.dp
                    ),
                    eventListener = eventListener,
                    textStyle = { codeBlockStyle() },
                    lineBreakByContent = lineBreakByContent,
                    emptyErase = EmptyErase.CHANGE_TYPE,
                    enabled = editable,
                    isDarkTheme = isDarkTheme,
                    aiExplanation = aiExplanation,
                    onSelectionLister = manager::toggleSelection,
                    textToolbox = textToolbox,
                    slashCommands = slashCommands,
                    slashCommandsEnabled = slashCommandsEnabled,
                    spellChecker = null // Don't spell check code blocks
                )
            }
        )

        val swipeTextDrawer = swipeTextDrawer(
            manager = manager,
            dragIconWidth = dragIconWidth,
            isDesktop = isDesktop,
            config = drawConfig,
            enabled = editable,
            endContent = headerEndContent,
            receiveExternalFile = receiveExternalFile
        ) {
            innerMessageDrawer(commonTextModifier, EmptyErase.DELETE)
        }

        val aiAnswerDrawer = AiAnswerDrawer(
            customBackgroundColor = MaterialTheme.colorScheme.surfaceVariant,
            dragIconWidth = dragIconWidth,
            config = drawConfig,
            enabled = true,
            paddingValues = PaddingValues(start = 4.dp, top = 16.dp, bottom = 16.dp),
            receiveExternalFile = receiveExternalFile,
            onSelected = manager::onSelected,
            onDragHover = manager::onDragHover,
            onDragStart = manager::onDragStart,
            onDragStop = manager::onDragStop,
            moveRequest = manager::moveRequest,
            acceptStoryStep = manager::acceptStoryStep,
            showActionsAlways = !isDesktop,
            isDesktop = isDesktop,
            onFocusChanged = manager::onFocusChange
        )

        val dividerDrawer = DividerDrawer(
            dragIconWidth = dragIconWidth,
            config = drawConfig,
            enabled = true,
            paddingValues = PaddingValues(0.dp),
            receiveExternalFile = receiveExternalFile,
            onSelected = manager::onSelected,
            onDragHover = manager::onDragHover,
            onDragStart = manager::onDragStart,
            onDragStop = manager::onDragStop,
            moveRequest = manager::moveRequest,
            color = drawConfig.dividerColor()
        )

        val documentLinkDrawer = DocumentLinkDrawer(
            dragIconWidth = dragIconWidth,
            config = drawConfig,
            enabled = true,
            paddingValues = PaddingValues(start = 4.dp, top = 0.dp, bottom = 0.dp),
            receiveExternalFile = receiveExternalFile,
            onSelected = manager::onSelected,
            onDragHover = manager::onDragHover,
            onDragStart = manager::onDragStart,
            onDragStop = manager::onDragStop,
            moveRequest = manager::moveRequest,
            leadingIcon = linkLeadingIcon,
            cardPreview = manager::documentCardPreview,
            onClick = onDocumentLinkClick
        )

        val linkCardDrawer = LinkCardDrawer(
            dragIconWidth = dragIconWidth,
            config = drawConfig,
            enabled = editable,
            paddingValues = PaddingValues(start = 4.dp, top = 0.dp, bottom = 0.dp),
            receiveExternalFile = receiveExternalFile,
            onSelected = manager::onSelected,
            onDragHover = manager::onDragHover,
            onDragStart = manager::onDragStart,
            onDragStop = manager::onDragStop,
            moveRequest = manager::moveRequest
        )

        val checkItemDrawer = checkItemDrawer(
            manager = manager,
            isDesktop = isDesktop,
            modifier = Modifier,
            dragIconWidth = dragIconWidth,
            config = drawConfig,
            enabled = editable,
            receiveExternalFile = receiveExternalFile,
            checkBoxPadding = PaddingValues(
                start = drawConfig.checkBoxStartPadding.dp,
                end = drawConfig.checkBoxEndPadding.dp,
            )
        ) {
            innerMessageDrawer(Modifier, EmptyErase.CHANGE_TYPE)
        }

        val unOrderedListItemDrawer =
            unOrderedListItemDrawer(
                manager = manager,
                isDesktop = isDesktop,
                enabled = editable,
                dragIconWidth = dragIconWidth,
                config = drawConfig,
                receiveExternalFile = receiveExternalFile,
                checkBoxPadding = PaddingValues(
                    start = drawConfig.listItemStartPadding.dp,
                    end = drawConfig.listItemEndPadding.dp
                )
            ) {
                innerMessageDrawer(commonTextModifier, EmptyErase.CHANGE_TYPE)
            }

        val headerDrawer = headerDrawer(
            manager = manager,
            enabled = editable,
            // A little room above the header, like the Swift apps, with every corner round.
            modifier = Modifier.padding(top = 8.dp).clip(RoundedCornerShape(8.dp)),
            headerClick = onHeaderClick,
            onKeyEvent = eventListener,
            lineBreakByContent = lineBreakByContent,
            selectionState = manager.selectionState,
            drawConfig = drawConfig,
            fontFamily = fontFamily,
            isDarkTheme = isDarkTheme,
            forceEditorButtonAppear = !isDesktop
        )

        val imageDrawer = ImageDrawer(
            config = drawConfig,
            onSelected = manager::onSelected,
            containerModifier = Modifier::defaultImageShape,
            mergeRequest = manager::mergeRequest,
            onDelete = manager::onDelete,
            onDragStart = manager::onDragStart,
            onDragStop = manager::onDragStop
        )

        val imageDrawerInGroup = ImageDrawer(
            config = drawConfig,
            onSelected = manager::onSelected,
            containerModifier = Modifier::defaultImageShape,
            mergeRequest = manager::mergeRequest,
            onDelete = manager::onDelete,
            onDragStart = manager::onDragStart,
            onDragStop = manager::onDragStop
        )

        val loadingDrawer = LoadingDrawer()
        val skeletonDrawer = SkeletonDrawer()

        val equationsDrawer = EquationDrawer(
            showEditAlways = !isDesktop,
            customBackgroundColor = MaterialTheme.colorScheme.surfaceVariant,
            dragIconWidth = dragIconWidth,
            config = drawConfig,
            enabled = true,
            receiveExternalFile = receiveExternalFile,
            onSelected = manager::onSelected,
            onDragHover = manager::onDragHover,
            onDragStart = manager::onDragStart,
            onDragStop = manager::onDragStop,
            moveRequest = manager::moveRequest,
            onEditClick = manager::onEquationEdition
        )

        return buildMap {
            put(StoryTypes.TEXT.type.number, swipeTextDrawer)
            put(StoryTypes.ADD_BUTTON.type.number, AddButtonDrawer())
            put(
                StoryTypes.SPACE.type.number,
                SpaceDrawer(
                    drawConfig,
                    moveRequest = manager::moveRequest,
                )
            )
            put(
                StoryTypes.ON_DRAG_SPACE.type.number,
                SpaceDrawer(
                    drawConfig,
                    moveRequest = manager::moveRequest,
                    backgroundColor = Color.Gray,
                )
            )
            put(
                StoryTypes.LAST_SPACE.type.number,
                LastEmptySpace(
                    moveRequest = manager::moveRequest,
                    click = manager::clickAtTheEnd,
                    height = marginAtBottom
                )
            )
            put(StoryTypes.CHECK_ITEM.type.number, checkItemDrawer)
            put(StoryTypes.UNORDERED_LIST_ITEM.type.number, unOrderedListItemDrawer)
            put(StoryTypes.TITLE.type.number, headerDrawer)
            put(StoryTypes.CODE_BLOCK.type.number, codeBlockDrawer)
            put(StoryTypes.IMAGE.type.number, imageDrawer)
            put(StoryTypes.GROUP_IMAGE.type.number, RowGroupDrawer(imageDrawerInGroup))
            put(StoryTypes.AI_ANSWER.type.number, aiAnswerDrawer)
            put(StoryTypes.LOADING.type.number, loadingDrawer)
            put(StoryTypes.SKELETON.type.number, skeletonDrawer)
            put(StoryTypes.DOCUMENT_LINK.type.number, documentLinkDrawer)
            put(StoryTypes.DOCUMENT_CARD.type.number, documentLinkDrawer)
            put(StoryTypes.DIVIDER.type.number, dividerDrawer)
            put(StoryTypes.LINK_CARD.type.number, linkCardDrawer)
            put(StoryTypes.EQUATION.type.number, equationsDrawer)
            put(
                StoryTypes.SPREADSHEET.type.number,
                SpreadsheetDrawer(
                    dragIconWidth = dragIconWidth,
                    config = drawConfig,
                    isDesktop = isDesktop,
                    onSelected = manager::onSelected,
                    onDragHover = manager::onDragHover,
                    onDragStart = manager::onDragStart,
                    onDragStop = manager::onDragStop,
                    moveRequest = manager::moveRequest,
                    enabled = editable,
                    receiveExternalFile = receiveExternalFile,
                    onCellTextChange = { spreadsheetId, rowIndex, cellIndex, newText ->
                        manager.updateSpreadsheetCell(spreadsheetId, rowIndex, cellIndex, newText)
                    },
                    onAddRow = { spreadsheetId ->
                        manager.addSpreadsheetRow(spreadsheetId)
                    },
                    onAddColumn = { spreadsheetId ->
                        manager.addSpreadsheetColumn(spreadsheetId)
                    },
                    onColumnWidthChange = { spreadsheetId, columnIndex, newWidth ->
                        manager.updateSpreadsheetColumnWidth(spreadsheetId, columnIndex, newWidth)
                    },
                    onColumnResizeStart = manager::disableDragSelection,
                    onColumnResizeEnd = manager::enableDragSelection,
                    onDeleteRow = { spreadsheetId, rowIndex ->
                        manager.deleteSpreadsheetRow(spreadsheetId, rowIndex)
                    },
                    onDeleteColumn = { spreadsheetId, columnIndex ->
                        manager.deleteSpreadsheetColumn(spreadsheetId, columnIndex)
                    },
                    onAddRowAt = { spreadsheetId, rowIndex ->
                        manager.addSpreadsheetRowAt(spreadsheetId, rowIndex)
                    },
                    onAddColumnAt = { spreadsheetId, columnIndex ->
                        manager.addSpreadsheetColumnAt(spreadsheetId, columnIndex)
                    },
                    onMoveRow = { spreadsheetId, fromIndex, toIndex ->
                        manager.moveSpreadsheetRow(spreadsheetId, fromIndex, toIndex)
                    },
                    onMoveColumn = { spreadsheetId, fromIndex, toIndex ->
                        manager.moveSpreadsheetColumn(spreadsheetId, fromIndex, toIndex)
                    }
                )
            )
        }
    }
}

@Composable
private fun RowScope.messageDrawer(
    manager: WriteopiaStateManager,
    modifier: Modifier = Modifier,
    aiExplanation: String,
    textStyle: @Composable (StoryStep) -> TextStyle = { defaultTextStyle(it) },
    lineBreakByContent: Boolean,
    enabled: Boolean,
    isDarkTheme: Boolean,
    emptyErase: EmptyErase,
    eventListener: (KeyEvent, TextFieldValue, StoryStep, String, EmptyErase, Int, EndOfText) -> Boolean,
    onSelectionLister: (String) -> Unit,
    textToolbox: @Composable (Boolean) -> Unit,
    slashCommands: List<SlashCommand> = defaultSlashCommands,
    slashCommandsEnabled: Boolean = true,
    spellChecker: SpellChecker? = null,
    mentionUsersState: StateFlow<ResultData<List<MentionUser>>> = MutableStateFlow(ResultData.Idle()),
    onMentionSearch: (String) -> Unit = {},
    onMentionDismiss: () -> Unit = {}
): TextDrawer =
    TextDrawer(
        modifier = modifier.weight(1F),
        onKeyEvent = eventListener,
        onTextEdit = manager::handleTextInput,
        textStyle = textStyle,
        onFocusChanged = { position, focus ->
            manager.onFocusChange(position, focus.isFocused)
        },
        lineBreakByContent = lineBreakByContent,
        enabled = enabled,
        emptyErase = emptyErase,
        selectionState = manager.selectionState,
        onSelectionLister = onSelectionLister,
        isDarkTheme = isDarkTheme,
        aiExplanation = aiExplanation,
        textToolbox = textToolbox,
        slashCommands = slashCommands,
        slashCommandsEnabled = slashCommandsEnabled,
        mentionUsersState = mentionUsersState,
        onMentionSearch = onMentionSearch,
        onMentionDismiss = onMentionDismiss,
        spellChecker = spellChecker
    )
