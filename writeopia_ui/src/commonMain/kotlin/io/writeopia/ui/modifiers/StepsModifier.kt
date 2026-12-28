package io.writeopia.ui.modifiers

import io.writeopia.sdk.utils.iterables.Rank
import io.writeopia.sdk.models.id.GenerateId
import io.writeopia.sdk.models.story.StoryStep
import io.writeopia.sdk.models.story.StoryTypes
import io.writeopia.sdk.models.story.TagInfo
import io.writeopia.ui.model.DrawStory

object StepsModifier {

    const val CODE_BLOCK_POSITION_KEY = "codeBlockPosition"
    const val CODE_BLOCK_LINE_NUMBER_KEY = "codeBlockLineNumber"
    const val IS_INSIDE_CODE_BLOCK_KEY = "isInsideCodeBlock"

    fun modify(stories: List<DrawStory>, dragPosition: String): List<DrawStory> {
        val space = { StoryStep(type = StoryTypes.SPACE.type, localId = GenerateId.generate()) }
        // A fixed id too: the mobile list keys items by id, and the drag space must stay the same
        // item while it follows the drag.
        val onDragSpace = StoryStep(
            id = "onDragSpace",
            type = StoryTypes.ON_DRAG_SPACE.type,
            localId = "onDragSpace"
        )
        val lastSpace = StoryStep(type = StoryTypes.LAST_SPACE.type)

        // Get the last story's position to check if we're dragging to the end
        val lastStoryPosition = stories.lastOrNull()?.position

        val parsed = stories.fold(emptyList<DrawStory>()) { acc, drawStory ->
            val index = drawStory.position
            val lastStep = acc.lastOrNull { draw ->
                draw.storyStep.type != StoryTypes.SPACE.type &&
                    draw.storyStep.type != StoryTypes.ON_DRAG_SPACE.type
            }?.storyStep

            val lastTags = lastStep?.tags ?: emptySet()
            val currentTags = drawStory.storyStep.tags
            val newTags = mergeTags(lastTags, currentTags)

            // Mark space between consecutive CODE_BLOCK items
            val lastIsCodeBlock = lastStep?.type == StoryTypes.CODE_BLOCK.type
            val currentIsCodeBlock = drawStory.storyStep.type == StoryTypes.CODE_BLOCK.type
            val isSpaceInsideCodeBlock = lastIsCodeBlock && currentIsCodeBlock

            // Highlight space before this story if dragPosition + 1 == index
            // (dragPosition is the position AFTER which we want to insert)
            val previousPosition = drawStory.storyStep.previousPosition
            val spaceStory =
                if (previousPosition == dragPosition) onDragSpace else space()

            val spaceExtraInfo = if (isSpaceInsideCodeBlock) {
                mapOf(IS_INSIDE_CODE_BLOCK_KEY to true)
            } else {
                emptyMap()
            }

            // A drop on the space goes right after the previous story, whatever its position
            val spaceDraw = DrawStory(
                storyStep = spaceStory.copy(tags = newTags),
                position = previousPosition ?: Rank.before(index),
                extraInfo = spaceExtraInfo
            )

            acc + spaceDraw + drawStory
        }

        // Add space after the last story that can be highlighted when dragging
        // Highlight if dragPosition equals the last story's position (INSIDE_DOWN on last story)
        val lastSpaceStory = if (lastStoryPosition != null && dragPosition == lastStoryPosition) {
            onDragSpace
        } else {
            lastSpace
        }

        // A drop on the last space goes right after the last story
        val fullStory = parsed + DrawStory(storyStep = lastSpaceStory, position = lastStoryPosition ?: Rank.FIRST)

        val fixedPositions = addPositionToTags(fullStory)
        val fixedCodeBlockPositions = addPositionToCodeBlocks(fixedPositions)
        return fixedCodeBlockPositions
    }

    private fun mergeTags(tags1: Set<TagInfo>, tags2: Set<TagInfo>): Set<TagInfo> {
        val enums1 = tags1.filter { it.tag.hasPosition() }.toSet()
        val enums2 = tags2.filter { it.tag.hasPosition() }.toSet()

        return enums1.intersect(enums2) + tags2.filter { it.tag.isHidden() }
    }

    private fun addPositionToTags(stories: List<DrawStory>): List<DrawStory> {
        val resultList = mutableListOf<DrawStory>()

        val setTagPosition: (Iterable<TagInfo>, Int) -> List<TagInfo> = { tagInfoList, position ->
            tagInfoList
                .map { tagInfo ->
                    if (tagInfo.tag.hasPosition()) tagInfo.copy(position = position) else tagInfo
                }
        }

        val hasPositionTagFn: (DrawStory) -> Boolean = { draw ->
            draw.storyStep.tags.any { it.tag.hasPosition() }
        }

        for (i in 0..stories.lastIndex) {
            val draw = stories[i]
            val tags = draw.storyStep.tags

            if (tags.isNotEmpty()) {
                val hasPositionTag = tags.any { it.tag.hasPosition() }

                val previousTags = if (i > 0) hasPositionTagFn(stories[i - 1]) else false
                val nextTags =
                    if (i < stories.lastIndex) hasPositionTagFn(stories[i + 1]) else false

                val newTags = if (hasPositionTag) {
                    when {
                        i == 0 -> setTagPosition(tags, -1)

                        i == stories.lastIndex -> setTagPosition(tags, 1)

                        previousTags && !nextTags -> setTagPosition(tags, 1)

                        previousTags && nextTags -> setTagPosition(tags, 0)

                        !previousTags && nextTags -> setTagPosition(tags, -1)

                        !previousTags && !nextTags -> setTagPosition(tags, 2)

                        else -> setTagPosition(tags, 2)
                    }
                } else {
                    tags
                }

                val newStep = draw.storyStep.copy(tags = newTags.toSet())
                resultList.add(draw.copy(storyStep = newStep))
            } else {
                resultList.add(draw)
            }
        }

        return resultList
    }

    private fun addPositionToCodeBlocks(stories: List<DrawStory>): List<DrawStory> {
        val isCodeBlockFn: (DrawStory) -> Boolean = { draw ->
            draw.storyStep.type == StoryTypes.CODE_BLOCK.type
        }

        val isSpaceFn: (DrawStory) -> Boolean = { draw ->
            draw.storyStep.type == StoryTypes.SPACE.type ||
                draw.storyStep.type == StoryTypes.ON_DRAG_SPACE.type
        }

        // Find previous non-space item
        fun findPreviousContent(index: Int): DrawStory? {
            for (j in (index - 1) downTo 0) {
                if (!isSpaceFn(stories[j])) return stories[j]
            }
            return null
        }

        // Find next non-space item
        fun findNextContent(index: Int): DrawStory? {
            for (j in (index + 1)..stories.lastIndex) {
                if (!isSpaceFn(stories[j])) return stories[j]
            }
            return null
        }

        var lineNumber = 1

        return stories.mapIndexed { i, draw ->
            if (!isCodeBlockFn(draw)) {
                // Reset line number when we hit a non-code-block content item
                if (!isSpaceFn(draw)) {
                    lineNumber = 1
                }
                draw
            } else {
                val previousContent = findPreviousContent(i)
                val nextContent = findNextContent(i)

                val previousIsCodeBlock = previousContent?.let { isCodeBlockFn(it) } ?: false
                val nextIsCodeBlock = nextContent?.let { isCodeBlockFn(it) } ?: false

                val position = when {
                    !previousIsCodeBlock && !nextIsCodeBlock -> 2 // single
                    !previousIsCodeBlock && nextIsCodeBlock -> -1 // first
                    previousIsCodeBlock && nextIsCodeBlock -> 0   // middle
                    previousIsCodeBlock && !nextIsCodeBlock -> 1  // last
                    else -> 2
                }

                val currentLineNumber = if (!previousIsCodeBlock) 1 else lineNumber
                lineNumber = currentLineNumber + 1

                draw.copy(
                    extraInfo = draw.extraInfo + mapOf(
                        CODE_BLOCK_POSITION_KEY to position,
                        CODE_BLOCK_LINE_NUMBER_KEY to currentLineNumber
                    )
                )
            }
        }
    }
}
