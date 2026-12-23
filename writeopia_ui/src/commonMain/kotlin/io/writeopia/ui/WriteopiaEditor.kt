package io.writeopia.ui

import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import io.writeopia.ui.components.AutoScrollLazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import io.writeopia.sdk.models.story.StoryType
import io.writeopia.sdk.models.story.StoryTypes
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.writeopia.ui.utils.depthIndent
import io.writeopia.sdk.model.story.Selection
import io.writeopia.ui.draganddrop.target.DraggableScreen
import io.writeopia.ui.drawer.StoryStepDrawer
import io.writeopia.ui.model.DrawInfo
import io.writeopia.ui.model.DrawState
import io.writeopia.ui.model.DrawStory

@Composable
fun WriteopiaEditor(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    editable: Boolean = true,
    listState: LazyListState = rememberLazyListState(),
    drawers: Map<Int, StoryStepDrawer>,
    storyState: DrawState,
    keyFn: (DrawStory) -> Int = { drawStory ->
        drawStory.desktopKey + (drawStory.cursor?.position?.hashCode() ?: 0)
    },
    /** Scrolls the line that takes the focus into the list, as after a line break at the bottom. */
    followFocus: Boolean = false,
) {
    val content = storyState.stories
        .filterNot { draw ->
            draw.storyStep.tags.any { it.tag.isHidden() }
        }

    if (followFocus) {
        FollowFocus(listState, content, storyState.focus)
    }

    DraggableScreen(modifier = modifier) {
        AutoScrollLazyColumn(
            modifier = modifier,
            contentPadding = contentPadding,
            state = listState,
            content = {
                items(
                    content,
                    key = keyFn,
                    contentType = { drawStory -> drawStory.storyStep.type.number },
                    itemContent = { drawStory ->
                        val size = storyState.stories.size

                        val isOnDragSpace = drawStory.storyStep.localId == "onDragSpace"

                        Box(
                            modifier = Modifier
                                .animateItem(
                                    placementSpec = tween(
                                        durationMillis = if (isOnDragSpace) 80 else 100
                                    ),
                                    fadeInSpec = null,
                                    fadeOutSpec = null
                                )
                                .depthIndent(drawStory.storyStep)
                        ) {
                            drawers[drawStory.storyStep.type.number]?.Step(
                                step = drawStory.storyStep,
                                drawInfo = DrawInfo(
                                    editable = editable,
                                    focus = storyState.focus,
                                    position = drawStory.position,
                                    previousPosition = drawStory.storyStep.previousPosition,
                                    nextPosition = drawStory.storyStep.nextPosition,
                                    extraData = drawStory.extraInfo + mapOf("listSize" to size),
                                    selectMode = drawStory.isSelected,
                                    selection = drawStory.cursor ?: Selection.start()
                                )
                            )
                        }
                    }
                )
            }
        )
    }
}

/**
 * Brings the line with the focus into the list each time the focus moves to another line.
 *
 * A line outside the list isn't drawn, so it can't take the focus: after a line break at the
 * bottom of the screen the new line only got it once something scrolled it in. Scrolling right
 * away draws it in the next frame, while the line before still has the focus, so the virtual
 * keyboard never sees the focus go. The focus the document opens with doesn't scroll.
 */
@Composable
private fun FollowFocus(listState: LazyListState, content: List<DrawStory>, focus: String?) {
    val currentContent by rememberUpdatedState(content)
    val followed = remember { FollowedFocus(focus) }

    LaunchedEffect(focus) {
        // No focus keeps the line followed last: the search takes the focus away and closing it
        // gives it back to the same line, which must not scroll the list away from the match.
        if (focus == null || focus == followed.position) return@LaunchedEffect
        followed.position = focus

        val index = currentContent.indexOfFirst { draw ->
            draw.position == focus && !draw.storyStep.type.isSpace()
        }
        if (index >= 0) listState.bringIntoView(index)
    }
}

private class FollowedFocus(var position: String?)

private val spaceTypes = setOf(
    StoryTypes.SPACE.type.number,
    StoryTypes.LAST_SPACE.type.number,
    StoryTypes.ON_DRAG_SPACE.type.number,
)

/** The spaces between the lines carry the position of the line before them. */
private fun StoryType.isSpace(): Boolean = number in spaceTypes

private suspend fun LazyListState.bringIntoView(index: Int) {
    val visible = layoutInfo.visibleItemsInfo
    if (visible.isEmpty()) return
    val first = visible.first()
    val last = visible.last()

    when {
        index < first.index -> scrollToItem(index)

        // Far below: no size to go by.
        index > last.index + 2 -> scrollToItem(index)

        index > last.index -> {
            // Just below the list, so not measured yet: scroll by about one line, then fit it.
            val end = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
            val lastOverflow = (last.offset + last.size - end).coerceAtLeast(0)
            scrollBy((lastOverflow + last.size).toFloat())
            layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.let { fit(it) }
        }

        else -> visible.firstOrNull { it.index == index }?.let { fit(it) }
    }
}

/** Scrolls as little as needed for [item] to be all inside the list. */
private suspend fun LazyListState.fit(item: LazyListItemInfo) {
    val start = layoutInfo.viewportStartOffset + layoutInfo.beforeContentPadding
    val end = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding
    val itemEnd = item.offset + item.size

    when {
        // Taller than the list: leave it while any of it shows.
        item.size > end - start -> {
            if (itemEnd <= start || item.offset >= end) scrollBy((item.offset - start).toFloat())
        }

        itemEnd > end -> scrollBy((itemEnd - end).toFloat())

        item.offset < start -> scrollBy((item.offset - start).toFloat())
    }
}
