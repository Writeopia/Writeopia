package io.writeopia.sdk.models.story

import io.writeopia.sdk.models.id.GenerateId
import io.writeopia.sdk.models.link.DocumentLink
import io.writeopia.sdk.models.span.SpanInfo

/**
 * The model defining the information that can be draw in the screen. This is the most basic
 * building block of the library and can have many types like image, message, audio, video,
 * button, empty space, etc.
 *
 * @param id the ID of the story step. It should be used both in the database and backend.
 * @param localId This in a temporary ID that identifies the current drawing of the content
 * of the StoryStep. It should change everytime the StoryStep is going to be draw in the screen.
 * @param type [StoryType] The is the type that identifies the story step. The SDK supports many
 * different types like Message, Image, Check_Item, Space, Title, etc.
 * @param parentId The ID of a parent StoryStep, in case this StoryStep is inside a group.
 * @param url Used for fetch an image, video, audio or other type of content.
 * @param path Local path for content, like image, video, audio or other type of content.
 * @param text The text of the StoryStep.
 * @param checked If the type of this StorySteo is "check_item" or other type that can be checked
 * this parameter holds the information if it is checked or not.
 * @param steps List<StoryType> a groups of StorySteps that can be inside the current StoryStep, if
 * it is a group.
 * @param decoration [Decoration] The decoration fo the StoryStep.
 */
data class StoryStep(
    val id: String = GenerateId.generate(),
    val localId: String = GenerateId.generate(),
    val type: StoryType,
    val parentId: String? = null,
    val url: String? = null,
    val path: String? = null,
    val text: String? = null,
    val checked: Boolean? = false,
    val steps: List<StoryStep> = emptyList(),
    val tags: Set<TagInfo> = emptySet(),
    val spans: Set<SpanInfo> = emptySet(),
    val decoration: Decoration = Decoration(),
    val ephemeral: Boolean = false,
    /**
     * Indicates whether the content of this StoryStep is currently being loaded or processed.
     * When true, a loading indicator should be displayed (e.g., for image uploads).
     */
    val loading: Boolean = false,
    val documentLink: DocumentLink? = null,
    /**
     * The position this StoryStep was loaded with, for information: the key of the step in the
     * document map is its position, and the one saved. Positions are whole numbers, spaced
     * out by a gap, so steps can be added between two others without moving the rest.
     */
    val dbPosition: String? = null,
    /**
     * The position of the next StoryStep in the document. This is used to efficiently calculate
     * intermediate positions when inserting new content. It starts as null and is populated
     * when the document is loaded or created.
     */
    val nextPosition: String? = null,
    /**
     * The position of the previous StoryStep in the document. This is used to efficiently calculate
     * intermediate positions when inserting new content. It starts as null and is populated
     * when the document is loaded or created.
     */
    val previousPosition: String? = null,
    /**
     * The timestamp when this StoryStep was last updated. Used for conflict resolution during
     * backend sync. This is in epoch milliseconds.
     */
    val lastUpdatedAt: Long? = null,
    /**
     * How far the step is shifted to the right, like an item of a sub-list: from 0 (no shift)
     * to [MAX_DEPTH]. The drawers add [depth] steps of space at the start of the step.
     */
    val depth: Int = 0
) {

    val key: Int = localId.hashCode()

    val isGroup: Boolean = steps.isNotEmpty()

    /** This step at [depth], kept between 0 and [MAX_DEPTH]. */
    fun withDepth(depth: Int): StoryStep = copy(depth = clampDepth(depth))

    fun copyNewLocalId(localId: String = GenerateId.generate()): StoryStep = copy(localId = localId)

    fun isTitle(): Boolean = when (StoryTypes.fromNumber(this.type.number)) {
        StoryTypes.TEXT -> Tag.titleTags()
            .map { TagInfo(it) }
            .any { titleTag -> tags.contains(titleTag) }

        StoryTypes.TITLE -> true

        else -> false
    }

    companion object {
        /** The deepest a step can be shifted. */
        const val MAX_DEPTH = 2

        /** [depth] kept between 0 and [MAX_DEPTH], for values read from storage or the network. */
        fun clampDepth(depth: Int?): Int = (depth ?: 0).coerceIn(0, MAX_DEPTH)
    }
}
