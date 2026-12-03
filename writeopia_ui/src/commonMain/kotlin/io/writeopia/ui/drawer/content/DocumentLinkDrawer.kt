package io.writeopia.ui.drawer.content

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.writeopia.sdk.model.action.Action
import io.writeopia.sdk.model.draganddrop.DropInfo
import io.writeopia.sdk.models.files.ExternalFile
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.preview.DocumentCardPreview
import io.writeopia.ui.components.SwipeBox
import io.writeopia.ui.components.multiselection.SelectableByDrag
import io.writeopia.ui.draganddrop.target.DragRowTarget
import io.writeopia.ui.draganddrop.target.DropTargetVerticalDivision
import io.writeopia.ui.draganddrop.target.InBounds
import io.writeopia.ui.draganddrop.target.external.externalImageDropTarget
import io.writeopia.ui.draganddrop.target.external.shouldAcceptImageDrop
import io.writeopia.ui.drawer.StoryStepDrawer
import io.writeopia.ui.icons.WrSdkIcons
import io.writeopia.ui.image.HeaderImage
import io.writeopia.ui.model.DrawConfig
import io.writeopia.ui.model.DrawInfo

private const val DOCUMENT_CARD_WIDTH = 280
private const val DOCUMENT_CARD_HEIGHT = 132
private const val DOCUMENT_CARD_HEADER_HEIGHT = 48

/**
 * Drawer for the links to other documents. A [StoryTypes.DOCUMENT_LINK] is drawn as its title,
 * underlined; a [StoryTypes.DOCUMENT_CARD] as a wide card with the header (picture or color),
 * the title and the first lines of the document, which [cardPreview] loads (the title alone
 * while it loads or when the document is not on this device).
 */
class DocumentLinkDrawer(
    private val modifier: Modifier = Modifier,
    private val onSelected: (Boolean, String) -> Unit,
    private val dragIconWidth: Dp,
    private val config: DrawConfig,
    private val onDragHover: (String) -> Unit,
    private val onDragStart: () -> Unit,
    private val onDragStop: () -> Unit,
    private val moveRequest: (Action.Move) -> Unit,
    private val endContent: @Composable ((StoryStep, DrawInfo, Boolean) -> Unit)? = null,
    private val enabled: Boolean,
    private val paddingValues: PaddingValues = PaddingValues(0.dp),
    private val receiveExternalFile: (List<ExternalFile>, String) -> Unit,
    private val leadingIcon: ImageVector? = null,
    private val cardPreview: (suspend (String) -> DocumentCardPreview?)? = null,
    private val onClick: (String) -> Unit
) : StoryStepDrawer {

    @Composable
    override fun Step(step: StoryStep, drawInfo: DrawInfo) {
        val dropInfo = DropInfo(step, drawInfo.position)
        val interactionSource = remember { MutableInteractionSource() }
        val isHovered by interactionSource.collectIsHoveredAsState()

        SelectableByDrag(
            modifier = Modifier.dragAndDropTarget(
                shouldStartDragAndDrop = ::shouldAcceptImageDrop,
                target = externalImageDropTarget(
                    onStart = onDragStart,
                    onEnd = onDragStop,
                    onEnter = {
                        onDragHover(drawInfo.position)
                    },
                    onExit = {},
                    onFileReceived = { files ->
                        receiveExternalFile(files, drawInfo.position)
                    }
                )
            )
        ) { isInsideDrag ->
            if (isInsideDrag != null) {
                LaunchedEffect(isInsideDrag) {
                    onSelected(isInsideDrag, drawInfo.position)
                }
            }

            DropTargetVerticalDivision { inBound, data ->
                when (inBound) {
                    InBounds.OUTSIDE -> {}
                    InBounds.INSIDE_UP -> {
                        handleDrag(drawInfo.previousPosition ?: drawInfo.position, data)
                    }

                    InBounds.INSIDE_DOWN -> {
                        handleDrag(drawInfo.position, data)
                    }
                }

                SwipeBox(
                    modifier = modifier.hoverable(interactionSource),
                    activeColor = config.selectedColor(),
                    activeBorderColor = config.selectedBorderColor(),
                    isOnEditState = drawInfo.selectMode,
                    swipeListener = { isSelected ->
                        onSelected(isSelected, drawInfo.position)
                    },
                    paddingValues = paddingValues
                ) {
                    DragRowTarget(
                        modifier = Modifier.fillMaxWidth(),
                        dataToDrop = dropInfo,
                        showIcon = isHovered && enabled,
                        position = drawInfo.position,
                        dragIconWidth = dragIconWidth,
                        onDragStart = onDragStart,
                        onDragStop = onDragStop,
                        // The step draws no text, so on touch screens a press and hold anywhere on it starts the drag.
                        isHoldDraggable = true,
                        emptySpaceClick = {},
                        onClick = {
                            onSelected(!drawInfo.selectMode, drawInfo.position)
                        }
                    ) {
                        if (step.type.number == StoryTypes.DOCUMENT_CARD.type.number) {
                            DocumentCard(step, drawInfo)
                        } else {
                            TextLink(step, drawInfo, isHovered)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun TextLink(step: StoryStep, drawInfo: DrawInfo, isHovered: Boolean) {
        Row(
            modifier = Modifier
                .clickable {
                    step.documentLink?.id?.let(onClick)
                }.pointerHoverIcon(PointerIcon.Hand)
                .padding(
                    horizontal = config.linkHorizontalPadding.dp,
                    vertical = config.linkVerticalPadding.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            leadingIcon?.let { icon ->
                Icon(
                    modifier = Modifier.size(20.dp),
                    imageVector = icon,
                    contentDescription = "Document Link",
                    tint = MaterialTheme.colorScheme.onBackground
                )

                Spacer(modifier = Modifier.width(6.dp))
            }

            Text(
                modifier = Modifier,
                text = step.documentLink?.title ?: "New Document",
                style = TextStyle(
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 16.sp,
                    textDecoration = TextDecoration.Underline
//                            fontFamily = fontFamily
                ),
            )

            endContent?.invoke(step, drawInfo, isHovered)
        }
    }

    /**
     * A wide, short card, like the cards of the documents menu: the header of the document (its
     * picture, or its color) on top, then the title and the first two lines of text.
     */
    @Composable
    private fun DocumentCard(step: StoryStep, drawInfo: DrawInfo) {
        val documentId = step.documentLink?.id
        val preview by produceState<DocumentCardPreview?>(null, documentId, step.documentLink?.title) {
            value = documentId?.let { id -> cardPreview?.invoke(id) }
        }

        val title = preview?.title?.takeIf { it.isNotBlank() }
            ?: step.documentLink?.title?.takeIf { it.isNotBlank() }
            ?: "New Document"
        val lines = preview?.lines.orEmpty()
        val imageUrl = preview?.headerImageUrl
        val headerColor = preview?.headerColor

        Column(
            modifier = Modifier
                .padding(vertical = 4.dp)
                .size(width = DOCUMENT_CARD_WIDTH.dp, height = DOCUMENT_CARD_HEIGHT.dp)
                .testTag("DocumentCard_${drawInfo.position}")
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable { documentId?.let(onClick) }
                .pointerHoverIcon(PointerIcon.Hand)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(DOCUMENT_CARD_HEADER_HEIGHT.dp)
                    .background(
                        headerColor?.let(::Color) ?: MaterialTheme.colorScheme.surfaceContainerHighest
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (imageUrl != null) {
                    HeaderImage(
                        url = imageUrl,
                        contentDescription = null,
                        modifier = Modifier.matchParentSize()
                    )
                } else if (headerColor == null) {
                    Icon(
                        modifier = Modifier.size(24.dp),
                        imageVector = leadingIcon ?: WrSdkIcons.linkPage,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6F)
                    )
                }
            }

            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(
                    text = title,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (lines.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))

                    Text(
                        text = lines.joinToString("\n"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8F),
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    private fun handleDrag(position: String, data: DropInfo?) {
        onDragHover(position)

        if (data != null) {
            moveRequest(
                Action.Move(
                    data.info as StoryStep,
                    positionFrom = data.positionFrom,
                    positionTo = position
                )
            )
        }
    }
}
