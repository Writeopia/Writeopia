package io.writeopia.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import io.writeopia.sdk.models.span.Span
import io.writeopia.sdk.models.story.Tag
import io.writeopia.ui.icons.WrSdkIcons
import io.writeopia.ui.model.SelectionMetadata
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import org.jetbrains.compose.ui.tooling.preview.Preview

// Here
// This screen could live in a module for extra Composables. In the future there will be more
// buttons here
@Composable
fun EditionScreen(
    modifier: Modifier = Modifier,
    iconSize: Dp = 36.dp,
    highlightButtonColor: Color = Color.Unspecified,
    metadataState: Flow<Set<SelectionMetadata>>,
    onSpanClick: (Span) -> Unit = {},
    checkboxClick: () -> Unit = {},
    listItemClick: () -> Unit = {},
    codeBlockClick: () -> Unit = {},
    onBoxClick: () -> Unit = {},
    onCardClick: () -> Unit = {},
    onAiClick: () -> Unit = {},
    onDelete: () -> Unit = {},
    onCopy: () -> Unit = {},
    onCut: () -> Unit = {},
    onAddPage: () -> Unit = {},
    onClose: () -> Unit = {},
    titleClick: (Tag) -> Unit = {},
    isWorkspaceOfflineState: StateFlow<Boolean> = MutableStateFlow(false),
    onAddPageCard: () -> Unit = {},
    pageLinkLabel: String = "Page link",
    pageCardLabel: String = "Page card",
) {
    val iconPadding = PaddingValues(vertical = 4.dp)
    val clipShape = MaterialTheme.shapes.medium
    val spaceWidth = 8.dp
    val isWorkspaceOffline by isWorkspaceOfflineState.collectAsState()

    var showFontOptions by remember {
        mutableStateOf(false)
    }

    var showBoxCardOptions by remember {
        mutableStateOf(false)
    }

    Column(
        modifier = modifier
            .padding(4.dp)
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.primary),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            val tint = MaterialTheme.colorScheme.onPrimary

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()).weight(1F),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!isWorkspaceOffline) {
                    Icon(
                        modifier = Modifier
                            .clip(clipShape)
                            .clickable(onClick = onAiClick)
                            .size(iconSize)
                            .padding(iconPadding),
                        imageVector = WrSdkIcons.ai,
                        contentDescription = "AI",
                        tint = tint
                    )

                    Spacer(modifier = Modifier.width(spaceWidth))
                }

                Icon(
                    modifier = Modifier
                        .clip(clipShape)
                        .clickable {
                            onSpanClick(Span.BOLD)
                        }
                        .size(iconSize)
                        .padding(iconPadding),
                    imageVector = WrSdkIcons.bold,
                    contentDescription = "BOLD",
                    tint = tint
                )

                Icon(
                    modifier = Modifier
                        .clip(clipShape)
                        .clickable {
                            onSpanClick(Span.ITALIC)
                        }
                        .size(iconSize)
                        .padding(iconPadding),
                    imageVector = WrSdkIcons.italic,
                    contentDescription = "ITALIC",
                    tint = tint
                )

                Spacer(modifier = Modifier.width(spaceWidth))

                Icon(
                    modifier = Modifier
                        .clip(clipShape)
                        .clickable {
                            onSpanClick(Span.UNDERLINE)
                        }
                        .size(iconSize)
                        .padding(iconPadding),
                    imageVector = WrSdkIcons.underline,
                    contentDescription = "UNDERLINE",
                    tint = tint
                )

                Spacer(modifier = Modifier.width(spaceWidth))

                Icon(
                    modifier = Modifier
                        .clip(clipShape)
                        .clickable(onClick = checkboxClick)
                        .size(iconSize)
                        .padding(iconPadding),
                    imageVector = WrSdkIcons.checkbox,
                    contentDescription = "Checkbox",
//            contentDescription = stringResource(R.string.delete),
                    tint = tint
                )

                Spacer(modifier = Modifier.width(spaceWidth))

                Icon(
                    modifier = Modifier
                        .clip(clipShape)
                        .clickable(onClick = listItemClick)
                        .size(iconSize)
                        .padding(iconPadding),
                    imageVector = WrSdkIcons.list,
                    contentDescription = "List item",
//            contentDescription = stringResource(R.string.delete),
                    tint = tint
                )

                Spacer(modifier = Modifier.width(spaceWidth))

                Icon(
                    modifier = Modifier
                        .clip(clipShape)
                        .clickable(onClick = codeBlockClick)
                        .size(iconSize)
                        .padding(iconPadding),
                    imageVector = WrSdkIcons.code,
                    contentDescription = "Code block",
                    tint = tint
                )

                Spacer(modifier = Modifier.width(spaceWidth))

                val metadata by metadataState.collectAsState(emptySet())
                val boxCardColor = if (showBoxCardOptions ||
                    metadata.contains(SelectionMetadata.BOX) ||
                    metadata.contains(SelectionMetadata.CARD)
                ) {
                    highlightButtonColor
                } else {
                    Color.Unspecified
                }

                Icon(
                    modifier = Modifier
                        .clip(clipShape)
                        .background(color = boxCardColor, shape = clipShape)
                        .border(1.dp, color = boxCardColor, shape = clipShape)
                        .clickable {
                            showBoxCardOptions = !showBoxCardOptions
                            showFontOptions = false
                        }
                        .size(iconSize)
                        .padding(iconPadding),
                    imageVector = WrSdkIcons.spotlightIcon,
                    contentDescription = "Box/Card",
                    tint = tint
                )

                Spacer(modifier = Modifier.width(spaceWidth))

                val highlightColor = if (showFontOptions) {
                    highlightButtonColor
                } else {
                    Color.Unspecified
                }

                Icon(
                    modifier = Modifier
                        .clip(clipShape)
                        .background(color = highlightColor, shape = clipShape)
                        .border(1.dp, color = highlightColor, shape = clipShape)
                        .clickable {
                            showFontOptions = !showFontOptions
                            showBoxCardOptions = false
                        }
                        .size(iconSize)
                        .padding(iconPadding),
                    imageVector = WrSdkIcons.titleChange,
                    contentDescription = "Font Options",
                    tint = tint
                )

                Spacer(modifier = Modifier.width(spaceWidth))

                Box {
                    var showLinkOptions by remember { mutableStateOf(false) }

                    Icon(
                        modifier = Modifier
                            .clip(clipShape)
                            .clickable { showLinkOptions = true }
                            .size(iconSize)
                            .padding(iconPadding),
                        imageVector = WrSdkIcons.linkPage,
                        contentDescription = "Link to page",
                        tint = tint
                    )

                    DropdownMenu(
                        expanded = showLinkOptions,
                        onDismissRequest = { showLinkOptions = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(pageLinkLabel) },
                            onClick = {
                                showLinkOptions = false
                                onAddPage()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(pageCardLabel) },
                            onClick = {
                                showLinkOptions = false
                                onAddPageCard()
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.width(spaceWidth))

                Icon(
                    modifier = Modifier
                        .clip(clipShape)
                        .clickable(onClick = onCopy)
                        .size(iconSize)
                        .padding(iconPadding),
                    imageVector = WrSdkIcons.copy,
                    contentDescription = "Copy",
                    tint = tint
                )

                Spacer(modifier = Modifier.width(spaceWidth))

                Icon(
                    modifier = Modifier
                        .clip(clipShape)
                        .clickable(onClick = onCut)
                        .size(iconSize)
                        .padding(iconPadding),
                    imageVector = WrSdkIcons.scissors,
                    contentDescription = "Cut",
                    tint = tint
                )

                Spacer(modifier = Modifier.width(spaceWidth))

                Icon(
                    modifier = Modifier
                        .clip(clipShape)
                        .clickable(onClick = onDelete)
                        .size(iconSize)
                        .padding(iconPadding),
                    imageVector = WrSdkIcons.delete,
                    contentDescription = "Delete",
                    tint = tint
                )

                Spacer(modifier = Modifier.width(20.dp))
            }

            Icon(
                modifier = Modifier
                    .clip(clipShape)
                    .clickable(onClick = onClose)
                    .size(iconSize)
                    .padding(iconPadding),
                imageVector = WrSdkIcons.close,
                contentDescription = "Close",
//            contentDescription = stringResource(R.string.delete),
                tint = tint
            )
        }

        AnimatedVisibility(showFontOptions) {
            HeaderOptions(metadataState, highlightButtonColor, titleClick)
        }

        AnimatedVisibility(showBoxCardOptions) {
            BoxCardOptions(
                metadataState = metadataState,
                highlightButtonColor = highlightButtonColor,
                onBoxClick = onBoxClick,
                onCardClick = onCardClick
            )
        }
    }
}

@Composable
private fun HeaderOptions(
    metadataState: Flow<Set<SelectionMetadata>>,
    highlightButtonColor: Color,
    titleClick: (Tag) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        TitleChanges(
            metadataState = metadataState,
            highlightButtonColor = highlightButtonColor,
            titleClick = titleClick
        )
    }
}

@Composable
private fun BoxCardOptions(
    metadataState: Flow<Set<SelectionMetadata>>,
    highlightButtonColor: Color,
    onBoxClick: () -> Unit,
    onCardClick: () -> Unit
) {
    val metadata by metadataState.collectAsState(emptySet())
    val textStyle = MaterialTheme.typography.bodyMedium.copy(
        color = MaterialTheme.colorScheme.onPrimary
    )
    val fontWeight = FontWeight.Bold
    val padding = PaddingValues(vertical = 10.dp)
    val shape = MaterialTheme.shapes.medium

    val selectColor = { shouldHighlight: Boolean ->
        if (shouldHighlight) highlightButtonColor else Color.Unspecified
    }

    Row(
        modifier = Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        val isBoxSelected = metadata.contains(SelectionMetadata.BOX)

        Text(
            modifier = Modifier.weight(1F)
                .clip(shape)
                .clickable { onBoxClick() }
                .background(selectColor(isBoxSelected), shape)
                .padding(padding),
            text = "Box",
            style = textStyle,
            fontWeight = fontWeight,
            textAlign = TextAlign.Center
        )

        val isCardSelected = metadata.contains(SelectionMetadata.CARD)

        Text(
            modifier = Modifier.weight(1F)
                .clip(shape)
                .clickable { onCardClick() }
                .background(selectColor(isCardSelected), shape)
                .padding(padding),
            text = "Card",
            style = textStyle,
            fontWeight = fontWeight,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun TitleChanges(
    metadataState: Flow<Set<SelectionMetadata>>,
    modifier: Modifier = Modifier,
    highlightButtonColor: Color,
    titleClick: (Tag) -> Unit
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        val textAlign = TextAlign.Center
        val textStyle = MaterialTheme.typography.bodyMedium.copy(
            color = MaterialTheme.colorScheme.onPrimary
        )
        val fontWeight = FontWeight.Bold
        val padding = PaddingValues(vertical = 10.dp)

        val metadata by metadataState.collectAsState(emptySet())
        val hasTitle = metadata.contains(SelectionMetadata.TITLE)
        val shape = MaterialTheme.shapes.medium

        val selectColor = { shouldHighlight: Boolean ->
            if (shouldHighlight) highlightButtonColor else Color.Unspecified
        }

        Text(
            modifier = Modifier.weight(1F)
                .clip(shape)
                .clickable {
                    titleClick(Tag.H1)
                }
                .background(selectColor(hasTitle), shape)
                .padding(padding),
            text = "Title",
            style = textStyle,
            fontWeight = fontWeight,
            textAlign = textAlign
        )

        val hasSubTitle = metadata.contains(SelectionMetadata.SUBTITLE)

        Text(
            modifier = Modifier.weight(1F)
                .clip(shape)
                .clickable {
                    titleClick(Tag.H2)
                }
                .background(selectColor(hasSubTitle), shape)
                .padding(padding),
            text = "SubTitle",
            style = textStyle,
            fontWeight = fontWeight,
            textAlign = textAlign
        )

        val hasHeader = metadata.contains(SelectionMetadata.HEADING)

        Text(
            modifier = Modifier.weight(1F)
                .clip(shape)
                .clickable {
                    titleClick(Tag.H3)
                }
                .background(selectColor(hasHeader), shape)
                .padding(padding),
            text = "Header",
            style = textStyle,
            fontWeight = fontWeight,
            textAlign = textAlign
        )
    }
}

@Composable
fun EditionScreenForText(
    modifier: Modifier = Modifier,
    iconSize: Dp = 36.dp,
    onSpanClick: (Span) -> Unit = {},
    onLinkConfirm: (String) -> Unit = {},
) {
    val iconPadding = PaddingValues(vertical = 4.dp)
    val clipShape = MaterialTheme.shapes.medium
    val spaceWidth = 8.dp

    var showLinkScreen by remember { mutableStateOf(false) }

    Crossfade(showLinkScreen) { showLink ->
        if (showLink) {
            AddLinkScreen(
                modifier = Modifier,
                cancel = { showLinkScreen = false },
                onLinkConfirm = onLinkConfirm
            )
        } else {
            Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
                val tint = MaterialTheme.colorScheme.onPrimary

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        modifier = Modifier
                            .clip(clipShape)
                            .clickable {
                                onSpanClick(Span.BOLD)
                            }
                            .size(iconSize)
                            .padding(iconPadding),
                        imageVector = WrSdkIcons.bold,
                        contentDescription = "BOLD",
                        tint = tint,
                    )

                    Icon(
                        modifier = Modifier
                            .clip(clipShape)
                            .clickable {
                                onSpanClick(Span.ITALIC)
                            }
                            .size(iconSize)
                            .padding(iconPadding),
                        imageVector = WrSdkIcons.italic,
                        contentDescription = "ITALIC",
                        tint = tint
                    )

                    Spacer(modifier = Modifier.width(spaceWidth))

                    Icon(
                        modifier = Modifier
                            .clip(clipShape)
                            .clickable {
                                onSpanClick(Span.UNDERLINE)
                            }
                            .size(iconSize)
                            .padding(iconPadding),
                        imageVector = WrSdkIcons.underline,
                        contentDescription = "UNDERLINE",
                        tint = tint
                    )

                    Spacer(modifier = Modifier.width(spaceWidth))

                    Icon(
                        modifier = Modifier
                            .clip(clipShape)
                            .clickable {
                                showLinkScreen = true
                            }
                            .size(iconSize)
                            .padding(PaddingValues(vertical = 5.dp)),
                        imageVector = WrSdkIcons.linkPage,
                        contentDescription = "Link to page",
                        tint = tint
                    )

                    Spacer(modifier = Modifier.width(spaceWidth))

                    Icon(
                        modifier = Modifier
                            .clip(clipShape)
                            .clickable {
                                onSpanClick(Span.HIGHLIGHT_YELLOW)
                            }
                            .size(iconSize)
                            .padding(iconPadding),
                        imageVector = WrSdkIcons.highlight,
                        contentDescription = "Highlight Yellow",
                        tint = Color(0xFFFFEB3B)
                    )

                    Icon(
                        modifier = Modifier
                            .clip(clipShape)
                            .clickable {
                                onSpanClick(Span.HIGHLIGHT_GREEN)
                            }
                            .size(iconSize)
                            .padding(iconPadding),
                        imageVector = WrSdkIcons.highlight,
                        contentDescription = "Highlight Green",
                        tint = Color(0xFF4CAF50)
                    )

                    Icon(
                        modifier = Modifier
                            .clip(clipShape)
                            .clickable {
                                onSpanClick(Span.HIGHLIGHT_RED)
                            }
                            .size(iconSize)
                            .padding(iconPadding),
                        imageVector = WrSdkIcons.highlight,
                        contentDescription = "Highlight Red",
                        tint = Color(0xFFF44336)
                    )

//            Spacer(modifier = Modifier.width(spaceWidth))
//
//            Icon(
//                modifier = Modifier
//                    .clip(clipShape)
//                    .clickable(onClick = onCopy)
//                    .size(iconSize)
//                    .padding(iconPadding),
//                imageVector = WrSdkIcons.copy,
//                contentDescription = "Copy",
//                tint = tint
//            )
//
//            Spacer(modifier = Modifier.width(spaceWidth))
//
//            Icon(
//                modifier = Modifier
//                    .clip(clipShape)
//                    .clickable(onClick = onCut)
//                    .size(iconSize)
//                    .padding(iconPadding),
//                imageVector = Icons.Default.ContentCut,
//                contentDescription = "Cut",
//                tint = tint
//            )

//            Spacer(modifier = Modifier.width(spaceWidth))
//
//            Icon(
//                modifier = Modifier
//                    .clip(clipShape)
//                    .clickable(onClick = onAddPage)
//                    .size(iconSize)
//                    .padding(iconPadding),
//                imageVector = WrSdkIcons.linkPage,
//                contentDescription = "Link to page",
//                tint = tint
//            )
                }
            }
        }
    }
}

@Composable
private fun AddLinkScreen(
    modifier: Modifier = Modifier,
    cancel: () -> Unit,
    onLinkConfirm: (String) -> Unit = {},
) {
    var linkText by remember { mutableStateOf("") }

    Popup(properties = PopupProperties(focusable = true), onDismissRequest = cancel) {
        Card(modifier = modifier.shadow(elevation = 6.dp, shape = CardDefaults.shape)) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicTextField(
                    modifier = Modifier.width(300.dp),
                    value = linkText,
                    onValueChange = { linkText = it },
                    maxLines = 1,
                    singleLine = true,
                    textStyle = MaterialTheme.typography
                        .bodyMedium
                        .copy(color = MaterialTheme.colorScheme.onBackground),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.onBackground)
                )

                Spacer(modifier = Modifier.width(8.dp))

                Icon(
                    imageVector = WrSdkIcons.check,
                    contentDescription = "Confirm",
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.medium)
                        .clickable {
                            onLinkConfirm(linkText)
                        }
                        .size(28.dp)
                        .padding(4.dp),
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
        }
    }
}

@Preview
@Composable
fun EditionScreenPreview() {
    EditionScreen(metadataState = flow { })
}
